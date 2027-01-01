package app.hito.android.core

import app.hito.kit.api.HitoAPI
import app.hito.kit.api.Page
import app.hito.kit.catalog.Playlist
import app.hito.kit.copies.PhoneCopies
import app.hito.kit.copies.PhoneCopyStore
import app.hito.kit.copies.PhoneDownload
import app.hito.kit.library.Library
import app.hito.kit.library.Track
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PhoneLibrary(
    private val api: HitoAPI,
    val account: String,
    private val store: PhoneCopyStore,
    private val scope: CoroutineScope,
    playable: suspend (File) -> Boolean,
    private val disk: CoroutineDispatcher = Dispatchers.IO
) {
    sealed interface Status {
        data object Absent : Status
        data class Downloading(val done: Int, val total: Int) : Status
        data class Paused(val done: Int, val total: Int) : Status
        data class Ready(val bytes: Long) : Status
    }

    data class State(
        val copies: PhoneCopies = PhoneCopies(),
        val reason: String? = null,
        val failed: Set<String> = emptySet(),
        val running: Boolean = false
    ) {
        fun status(id: String): Status {
            if (copies.group(id) == null) return Status.Absent
            val pending = copies.pending(id)
            if (pending.isEmpty()) return Status.Ready(copies.bytes(id))
            val total = copies.wanted(id).size
            val done = total - pending.size
            return if (running && pending.any { it.id !in failed }) {
                Status.Downloading(done, total)
            } else {
                Status.Paused(done, total)
            }
        }
    }

    private val _state = MutableStateFlow(State(copies = store.load()))
    val state: StateFlow<State> = _state.asStateFlow()

    var report: ((Throwable) -> Unit)? = null

    private val download = PhoneDownload(api, playable)
    private val writing = Any()
    private var job: Job? = null
    private var current: String? = null
    private var generation = 0

    @Volatile
    private var stopped = false

    init {
        store.tidy(_state.value.copies)
    }

    fun file(recording: String): File? =
        _state.value.copies.files[recording]?.let { store.file(it) }?.takeIf { it.isFile }

    fun gain(recording: String): Double? = _state.value.copies.files[recording]?.gainDb

    fun start(group: PhoneCopies.Group) {
        _state.update { it.copy(failed = emptySet()) }
        refresh(group)
    }

    suspend fun startLiked() {
        _state.update { it.copy(failed = emptySet()) }
        refreshLiked()
    }

    fun refresh(group: PhoneCopies.Group) {
        settle { it.keep(group) }
    }

    suspend fun refreshLiked() {
        val library = Library(api)
        val tracks = ArrayList<Track>()
        while (true) {
            val page = library.tracks(offset = tracks.size, liked = true)
            tracks += page.items
            if (page.items.isEmpty() || tracks.size >= page.total) break
        }
        refresh(PhoneCopies.Group.liked(tracks))
    }

    fun remove(id: String) {
        settle { it.remove(id) }
    }

    fun keepOnly(playlists: List<Playlist>) {
        if (_state.value.copies.playlists.isEmpty()) return
        val ids = playlists.mapTo(HashSet()) { it.id }
        settle { it.keepOnly(ids) }
    }

    fun retry() {
        _state.update { it.copy(failed = emptySet()) }
        run()
    }

    fun resume() {
        run()
    }

    fun allowOffline(allowed: Boolean) {
        if (stopped || _state.value.copies.opensOffline == allowed) return
        _state.update { it.copy(copies = it.copies.copy(opensOffline = allowed)) }
        persist()
    }

    fun stop() {
        halt()
        synchronized(writing) { stopped = true }
    }

    private fun settle(change: (PhoneCopies) -> PhoneCopies.Change) {
        if (stopped) return
        val result = change(_state.value.copies)
        _state.update { it.copy(copies = result.copies) }
        store.delete(result.dropped)
        persist()
        val fetching = current
        if (fetching != null && !result.copies.wants(fetching)) halt()
        run()
    }

    private fun persist() {
        scope.launch(disk) {
            synchronized(writing) {
                if (stopped) return@synchronized
                try {
                    store.save(_state.value.copies)
                } catch (_: IOException) {
                    HitoLogger.error(CATEGORY, "phone_copies.list_not_saved")
                }
            }
        }
    }

    private fun halt() {
        generation += 1
        job?.cancel()
        job = null
        current = null
        _state.update { it.copy(running = false) }
    }

    private fun run() {
        val before = _state.value
        if (stopped || before.running || before.copies.next(before.failed) == null) return
        try {
            store.prepare()
        } catch (_: IOException) {
            _state.update { it.copy(reason = NO_ROOM) }
            return
        }
        generation += 1
        val mine = generation
        _state.update { it.copy(running = true, reason = null) }
        job = scope.launch {
            while (fetchNext(mine)) Unit
            if (generation == mine) {
                current = null
                _state.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun fetchNext(mine: Int): Boolean {
        if (generation != mine) return false
        val now = _state.value
        val track = now.copies.next(now.failed) ?: return false
        current = track.id
        val started = System.nanoTime()
        val saved = try {
            download.fetch(track.id, store.folder)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (generation != mine) return false
            return passes(track.id, error)
        }
        if (generation != mine) {
            if (track.id !in _state.value.copies.files) store.delete(mapOf(track.id to saved))
            return false
        }
        _state.update { it.copy(copies = it.copies.add(saved, track.id)) }
        persist()
        HitoLogger.info(
            CATEGORY,
            "phone_copies.saved",
            "bytes" to saved.bytes,
            "ms" to (System.nanoTime() - started) / 1_000_000L
        )
        val cover = download.cover(track.id)
        if (cover != null && generation == mine) {
            withContext(disk) { store.saveCover(cover, track.id) }
        }
        return generation == mine
    }

    private fun passes(recording: String, error: Exception): Boolean {
        val reason = when (error) {
            is PhoneDownload.Problem.Refused -> error.reason
            is PhoneDownload.Problem.NoSpace -> {
                HitoLogger.info(CATEGORY, "phone_copies.no_space")
                _state.update { it.copy(reason = NO_ROOM) }
                return false
            }
            is HitoAPI.Problem.NoAnswer, is HitoAPI.Problem.Certificate -> {
                HitoLogger.info(CATEGORY, "phone_copies.server_unreachable")
                _state.update { it.copy(reason = "Waiting for your server.") }
                report?.invoke(error)
                return false
            }
            is HitoAPI.Problem.SignedOut, is HitoAPI.Problem.Locked -> {
                report?.invoke(error)
                return false
            }
            is HitoAPI.Problem.ProviderBusy -> "The music service is busy. Try again in a while."
            else -> "Some tracks have no source that can be saved."
        }
        HitoLogger.info(CATEGORY, "phone_copies.track_missed")
        _state.update { it.copy(reason = reason, failed = it.failed + recording) }
        return true
    }

    companion object {
        private const val CATEGORY: String = "phone-copies"
        private const val NO_ROOM: String = "This phone has no room for more music."
    }
}

fun PhoneLibrary?.likedPages(library: Library, unreachable: Boolean): suspend (Int) -> Page<Track> {
    val copies = this?.state?.value?.copies
    if (copies?.group(PhoneCopies.Group.LIKED) == null) {
        return { offset -> library.tracks(offset = offset, liked = true) }
    }
    val saved = copies.offline(PhoneCopies.Group.LIKED).filter { it.isPlayable }
    val page = Page(items = saved, total = saved.size, offset = 0)
    if (unreachable) return { page }
    return { offset ->
        try {
            library.tracks(offset = offset, liked = true)
        } catch (error: HitoAPI.Problem.NoAnswer) {
            if (offset != 0) throw error
            page
        }
    }
}
