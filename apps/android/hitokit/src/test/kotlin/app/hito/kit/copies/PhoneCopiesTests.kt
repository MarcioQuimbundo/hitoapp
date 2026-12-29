package app.hito.kit.copies

import app.hito.kit.catalog.Playlist
import app.hito.kit.catalog.PlaylistDetail
import app.hito.kit.library.Track
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PhoneCopiesTests {
    @get:Rule
    val temporary = TemporaryFolder()

    private val first = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a11"
    private val second = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a12"
    private val third = "7b0a62c1-58e4-4d2b-9c59-7c1d1b0d3a13"

    private fun track(id: String, ready: Boolean = true): Track = Track(
        id = id,
        title = "Song",
        artist = "Band",
        durationMs = 1000,
        available = ready,
        playsFromServices = false,
        liked = false
    )

    private fun group(id: String, vararg tracks: Track): PhoneCopies.Group = PhoneCopies.Group.of(
        PlaylistDetail(
            playlist = Playlist(id = id, name = id, kind = Playlist.Kind.LOCAL),
            origin = "Your playlist",
            tracks = tracks.toList()
        )
    )

    private fun saved(id: String, bytes: Long = 1): PhoneCopies.Saved = PhoneCopies.Saved("$id.mp3", bytes)

    @Test
    fun onlyReadyTracksAreFetchedAndEachOnce() {
        var copies = PhoneCopies().keep(
            group("p1", track(first), track(second, ready = false), track(first), track(third))
        ).copies
        assertEquals(listOf(first, third), copies.wanted("p1").map { it.id })
        assertEquals(first, copies.next(emptySet())?.id)
        assertEquals(third, copies.next(setOf(first))?.id)
        copies = copies.add(saved(first, 10), first).add(saved(third, 5), third)
        assertTrue(copies.pending("p1").isEmpty())
        assertEquals(15L, copies.bytes("p1"))
        assertEquals(listOf(true, false, true, true), copies.offline("p1").map { it.isPlayable })
        assertEquals("p1", copies.offlineDetail("p1")?.playlist?.id)
    }

    @Test
    fun aFileStaysWhileAnyPlaylistNeedsIt() {
        val copies = PhoneCopies()
            .keep(group("p1", track(first), track(second))).copies
            .keep(group("p2", track(second))).copies
            .add(saved(first), first)
            .add(saved(second), second)
        val removed = copies.remove("p1")
        assertEquals(setOf(first), removed.dropped.keys)
        assertEquals(setOf(second), removed.copies.files.keys)
        val emptied = removed.copies.keep(group("p2"))
        assertEquals(setOf(second), emptied.dropped.keys)
        assertTrue(emptied.copies.files.isEmpty())
    }

    @Test
    fun playlistsDeletedElsewhereGoAndLikedTracksStay() {
        val copies = PhoneCopies()
            .keep(group("p1", track(first))).copies
            .keep(PhoneCopies.Group.liked(listOf(track(second)))).copies
            .add(saved(first), first)
        val change = copies.keepOnly(setOf("p9"))
        assertEquals(setOf(first), change.dropped.keys)
        assertEquals(listOf(PhoneCopies.Group.LIKED), change.copies.groups.map { it.id })
    }

    @Test
    fun theListSurvivesARestartAndForgetsFilesThatAreGone() {
        val store = PhoneCopyStore(temporary.root, "a1")
        store.prepare()
        File(store.folder, "$first.mp3").writeText("audio")
        val copies = PhoneCopies(opensOffline = true)
            .keep(group("p1", track(first), track(second))).copies
            .add(saved(first), first)
            .add(saved(second), second)
        store.save(copies)
        val loaded = PhoneCopyStore(temporary.root, "a1").load()
        assertEquals(copies.groups, loaded.groups)
        assertTrue(loaded.opensOffline)
        assertEquals(setOf(first), loaded.files.keys)
    }

    @Test
    fun unfinishedAndUnknownFilesAreTidiedAway() {
        val store = PhoneCopyStore(temporary.root, "a1")
        store.prepare()
        File(store.folder, "$first.mp3").writeText("audio")
        File(store.folder, "$second.part").writeText("aud")
        store.saveCover(byteArrayOf(1), first)
        store.saveCover(byteArrayOf(1), third)
        val copies = PhoneCopies().keep(group("p1", track(first))).copies.add(saved(first), first)
        store.save(copies)
        store.tidy(copies)
        assertEquals(
            setOf("copies.json", "$first.mp3", "$first.cover"),
            store.folder.list().orEmpty().toSet()
        )
    }

    @Test
    fun eachAccountHasItsOwnFolder() {
        val one = PhoneCopyStore(temporary.root, "https://one|u1")
        val two = PhoneCopyStore(temporary.root, "https://one|u2")
        one.save(PhoneCopies().keep(group("p1", track(first))).copies)
        assertEquals(PhoneCopies(), two.load())
        assertFalse(one.folder.path.contains("u1"))
        two.clear()
        assertEquals(1, one.load().groups.size)
        one.clear()
        assertEquals(PhoneCopies(), one.load())
    }

    @Test
    fun coversAreFoundByTheirArtworkPathOnly() {
        val store = PhoneCopyStore(temporary.root, "a1")
        store.prepare()
        store.saveCover(byteArrayOf(7), first)
        assertArrayEquals(byteArrayOf(7), store.cover(track(first).artworkPath))
        assertNull(store.cover(track("../copies").artworkPath))
        assertNull(store.cover(listOf("api", "v1", "playlists", first, "artwork")))
        store.delete(mapOf(first to saved(first)))
        assertNull(store.cover(track(first).artworkPath))
    }
}
