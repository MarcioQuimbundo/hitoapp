package app.hito.kit.copies

import app.hito.kit.api.HitoAPI
import app.hito.kit.connection.ServerConnection
import app.hito.kit.media.CoverSize
import app.hito.kit.playback.AccountPlaybackStorage
import app.hito.kit.playback.AudioRequest
import app.hito.kit.playback.Playback
import app.hito.kit.playback.StreamingQuality
import app.hito.kit.playback.stream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class PhoneDownload(
    private val api: HitoAPI,
    private val playable: suspend (File) -> Boolean,
    private val wait: suspend (Long) -> Unit = { delay(it) }
) {
    sealed class Problem : Exception() {
        data class Refused(val reason: String) : Problem()
        data object NoSource : Problem()
        data object Unplayable : Problem()
        data object NotReadyInTime : Problem()
        data object NoSpace : Problem()
    }

    private val playback = Playback(api)
    private val copies = SavedCopies(api)
    private val client: OkHttpClient = api.client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun fetch(recording: String, into: File): PhoneCopies.Saved {
        if (!AccountPlaybackStorage.isValidUuid(recording)) throw Problem.NoSource
        kept(recording, into)?.let { return it }
        try {
            playback.locate(recording)
        } catch (_: Playback.Problem) {
            throw Problem.NoSource
        }
        val intent = try {
            if (copies.status(recording) == null) copies.save(recording, UUID.randomUUID()) else null
        } catch (refusal: SavedCopies.Refused) {
            throw Problem.Refused(refusal.reason)
        }
        try {
            waitUntilReady(recording)
            return kept(recording, into) ?: throw Problem.NoSource
        } finally {
            if (intent != null) giveBack(intent)
        }
    }

    suspend fun cover(recording: String): ByteArray? =
        try {
            val path = listOf("api", "v1", "recordings", recording, "artwork")
            api.getBytes(path, CoverSize.Large.query(path))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }

    private suspend fun giveBack(intent: String) {
        withContext(NonCancellable) {
            try {
                copies.remove(intent)
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun waitUntilReady(recording: String) {
        repeat(CHECKS) {
            when (copies.status(recording)?.state) {
                SavedCopy.State.READY -> return
                SavedCopy.State.FAILED, null -> throw Problem.NoSource
                SavedCopy.State.QUEUED,
                SavedCopy.State.RUNNING,
                SavedCopy.State.VERIFYING -> wait(CHECK_EVERY_MS)
            }
        }
        throw Problem.NotReadyInTime
    }

    private suspend fun kept(recording: String, into: File): PhoneCopies.Saved? {
        var unplayable = false
        for (source in playback.sources(recording)) {
            if (!source.ready || source.provider !in KEEPABLE) continue
            val audio = try {
                playback.prepare(recording, source = source.id)
            } catch (_: Playback.Problem.NoReadySource) {
                continue
            }
            val saved = try {
                transfer(audio, into)
            } finally {
                withContext(NonCancellable) { playback.release(audio.leaseId) }
            }
            if (saved != null) return saved
            unplayable = true
        }
        if (unplayable) throw Problem.Unplayable
        return null
    }

    private suspend fun transfer(audio: AudioRequest, into: File): PhoneCopies.Saved? {
        val original = api.request(listOf("api", "v1", "playback", "leases", audio.leaseId, "audio"))
        save(original, audio, into)?.let { return it }
        val choice = playback.stream(audio, quality = StreamingQuality.HIGH, fromSeconds = 0.0)
        if (choice.quality != StreamingQuality.HIGH) return null
        return save(original.newBuilder().url(choice.url).build(), audio, into)
    }

    private suspend fun save(request: Request, audio: AudioRequest, into: File): PhoneCopies.Saved? {
        val recording = audio.recordingId.lowercase()
        val part = File(into, "$recording.part")
        try {
            val head = receive(request, part)
            val kind = kind(head) ?: return null
            val target = File(into, "$recording.$kind")
            if (!part.renameTo(target)) throw Problem.NoSpace
            if (!playable(target)) {
                target.delete()
                return null
            }
            return PhoneCopies.Saved(name = target.name, bytes = target.length(), gainDb = audio.gainDb)
        } finally {
            part.delete()
        }
    }

    private suspend fun receive(request: Request, target: File): ByteArray =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(
                request.newBuilder()
                    .header("User-Agent", ServerConnection.userAgent)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .build()
            )
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(problem(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val received = response.use { runCatching { copy(it, target) } }
                    if (!continuation.isActive) {
                        target.delete()
                        return
                    }
                    received.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { continuation.resumeWithException(it) }
                    )
                }
            })
        }

    private fun copy(response: Response, target: File): ByteArray {
        when (response.code) {
            200 -> Unit
            401 -> throw HitoAPI.Problem.SignedOut
            423 -> throw HitoAPI.Problem.Locked
            in 400..499 -> throw HitoAPI.Problem.Refused(response.code)
            else -> throw HitoAPI.Problem.Unexpected(response.code)
        }
        val input = response.body?.byteStream() ?: throw HitoAPI.Problem.NoAnswer
        val output = writing { FileOutputStream(target) }
        try {
            var head = ByteArray(0)
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val count = reading(input, buffer)
                if (count < 0) break
                if (head.size < HEAD_BYTES) head += buffer.copyOf(minOf(count, HEAD_BYTES - head.size))
                writing { output.write(buffer, 0, count) }
            }
            writing { output.flush() }
            return head
        } finally {
            runCatching { output.close() }
        }
    }

    private fun reading(input: InputStream, buffer: ByteArray): Int =
        try {
            input.read(buffer)
        } catch (error: IOException) {
            throw problem(error)
        }

    private fun <T> writing(work: () -> T): T =
        try {
            work()
        } catch (_: IOException) {
            throw Problem.NoSpace
        }

    companion object {
        private val KEEPABLE: Set<String> = setOf("local", "download")
        private const val CHECKS: Int = 150
        private const val CHECK_EVERY_MS: Long = 2_000L
        private const val BUFFER_BYTES: Int = 64 * 1024
        private const val HEAD_BYTES: Int = 12

        private fun problem(error: IOException): HitoAPI.Problem =
            if (ServerConnection.problem(error) == ServerConnection.Problem.Certificate) {
                HitoAPI.Problem.Certificate
            } else {
                HitoAPI.Problem.NoAnswer
            }

        internal fun kind(head: ByteArray): String? {
            fun text(from: Int, to: Int): String? =
                if (head.size >= to) String(head, from, to - from, Charsets.ISO_8859_1) else null
            fun byte(at: Int): Int = head[at].toInt() and 0xFF
            return when {
                text(0, 3) == "ID3" -> "mp3"
                text(0, 4) == "fLaC" -> "flac"
                text(4, 8) == "ftyp" -> "m4a"
                text(0, 4) == "RIFF" -> "wav"
                text(0, 4) == "OggS" -> "ogg"
                text(0, 4) == "\u001AE\u00DF\u00A3" -> "webm"
                head.size < 2 || byte(0) != 0xFF -> null
                byte(1) and 0xF6 == 0xF0 -> "aac"
                byte(1) and 0xE0 == 0xE0 -> "mp3"
                else -> null
            }
        }
    }
}
