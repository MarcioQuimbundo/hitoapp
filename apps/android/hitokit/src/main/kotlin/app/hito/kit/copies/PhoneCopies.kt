package app.hito.kit.copies

import app.hito.kit.api.HitoJson
import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.PlaylistDetail
import app.hito.kit.library.Track
import app.hito.kit.playback.AccountPlaybackStorage
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.serialization.Serializable

@Serializable
data class PhoneCopies(
    val groups: List<Group> = emptyList(),
    val files: Map<String, Saved> = emptyMap(),
    val opensOffline: Boolean = false
) {
    @Serializable
    data class Saved(
        val name: String,
        val bytes: Long,
        val gainDb: Double? = null
    )

    @Serializable
    data class Group(
        val id: String,
        val playlist: Playlist? = null,
        val origin: String = "",
        val copied: Boolean = false,
        val tracks: List<Track>
    ) {
        companion object {
            const val LIKED: String = "liked-tracks"

            fun of(detail: PlaylistDetail): Group = Group(
                id = detail.playlist.id,
                playlist = detail.playlist,
                origin = detail.origin,
                copied = detail.copied,
                tracks = detail.tracks
            )

            fun liked(tracks: List<Track>): Group = Group(id = LIKED, tracks = tracks)
        }
    }

    data class Change(
        val copies: PhoneCopies,
        val dropped: Map<String, Saved>
    )

    val playlists: List<Playlist>
        get() = groups.mapNotNull { it.playlist }

    fun group(id: String): Group? = groups.firstOrNull { it.id == id }

    fun wanted(id: String): List<Track> =
        group(id)?.tracks.orEmpty()
            .filter { it.isPlayable || it.id in files }
            .distinctBy { it.id }

    fun pending(id: String): List<Track> = wanted(id).filter { it.id !in files }

    fun bytes(id: String): Long = wanted(id).sumOf { files[it.id]?.bytes ?: 0L }

    fun next(skipping: Set<String>): Track? =
        groups.firstNotNullOfOrNull { group ->
            pending(group.id).firstOrNull { it.id !in skipping }
        }

    fun wants(recording: String): Boolean =
        groups.any { group -> group.tracks.any { it.id == recording } }

    fun offline(id: String): List<Track> =
        group(id)?.tracks.orEmpty().map { it.copy(available = it.id in files, playsFromServices = false) }

    fun offlineDetail(id: String): PlaylistDetail? {
        val group = group(id) ?: return null
        val playlist = group.playlist ?: return null
        return PlaylistDetail(
            playlist = playlist,
            origin = group.origin,
            tracks = offline(id),
            copied = group.copied
        )
    }

    fun keep(group: Group): Change {
        val known = groups.any { it.id == group.id }
        val next = if (known) groups.map { if (it.id == group.id) group else it } else groups + group
        return copy(groups = next).withoutUnwanted()
    }

    fun remove(id: String): Change = copy(groups = groups.filter { it.id != id }).withoutUnwanted()

    fun keepOnly(playlists: Set<String>): Change =
        copy(groups = groups.filter { it.playlist == null || it.playlist.id in playlists }).withoutUnwanted()

    fun add(saved: Saved, recording: String): PhoneCopies = copy(files = files + (recording to saved))

    private fun withoutUnwanted(): Change {
        val wanted = groups.flatMapTo(HashSet()) { group -> group.tracks.map { it.id } }
        val (kept, dropped) = files.entries.partition { it.key in wanted }
        return Change(
            copies = copy(files = kept.associate { it.key to it.value }),
            dropped = dropped.associate { it.key to it.value }
        )
    }
}

class PhoneCopyStore(root: File, account: String) {
    val folder: File = File(root, folderName(account))

    private val list: File
        get() = File(folder, LIST)

    fun load(): PhoneCopies {
        val copies = try {
            HitoJson.decodeFromString(PhoneCopies.serializer(), list.readText())
        } catch (_: IOException) {
            return PhoneCopies()
        } catch (_: IllegalArgumentException) {
            return PhoneCopies()
        }
        return copies.copy(files = copies.files.filterValues { file(it).isFile })
    }

    fun save(copies: PhoneCopies) {
        prepare()
        val draft = File(folder, "$LIST.part")
        FileOutputStream(draft).use { output ->
            output.write(HitoJson.encodeToString(PhoneCopies.serializer(), copies).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (!draft.renameTo(list)) throw IOException("The list of phone copies wasn't replaced")
    }

    fun prepare() {
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) {
            throw IOException("The folder for phone copies wasn't created")
        }
    }

    fun tidy(copies: PhoneCopies) {
        val known = HashSet<String>()
        known.add(LIST)
        for ((recording, saved) in copies.files) {
            known.add(saved.name)
            known.add(coverName(recording))
        }
        folder.listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() }
    }

    fun file(saved: PhoneCopies.Saved): File = File(folder, saved.name)

    fun saveCover(bytes: ByteArray, recording: String) {
        if (!AccountPlaybackStorage.isValidUuid(recording)) return
        val target = File(folder, coverName(recording))
        try {
            target.writeBytes(bytes)
        } catch (_: IOException) {
            target.delete()
        }
    }

    fun cover(path: List<String>): ByteArray? {
        if (path.size != 5 || path[2] != "recordings" || path[4] != "artwork") return null
        if (!AccountPlaybackStorage.isValidUuid(path[3])) return null
        return try {
            File(folder, coverName(path[3])).readBytes()
        } catch (_: IOException) {
            null
        }
    }

    fun delete(files: Map<String, PhoneCopies.Saved>) {
        for ((recording, saved) in files) {
            file(saved).delete()
            File(folder, coverName(recording)).delete()
        }
    }

    fun clear() {
        folder.deleteRecursively()
    }

    companion object {
        private const val LIST: String = "copies.json"

        private fun coverName(recording: String): String = "${recording.lowercase()}.cover"

        private fun folderName(account: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(account.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
