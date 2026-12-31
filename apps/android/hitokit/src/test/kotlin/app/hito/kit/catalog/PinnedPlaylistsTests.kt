package app.hito.kit.catalog

import app.hito.kit.playback.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedPlaylistsTests {
    private val playlists = listOf("a", "b", "c").map { Playlist(id = it, name = it, kind = Playlist.Kind.LOCAL) }

    private fun PinnedPlaylists.order(): List<String> = ordered(playlists).map { it.id }

    @Test
    fun pinnedPlaylistsLeadInTheOrderTheyWerePinned() {
        assertEquals(playlists, PinnedPlaylists().ordered(playlists))
        val pins = PinnedPlaylists().setting("c", pinned = true).setting("b", pinned = true)
        assertEquals(listOf("c", "b", "a"), pins.order())
        assertEquals(listOf("b", "a", "c"), pins.setting("c", pinned = false).order())
    }

    @Test
    fun pinningTwiceKeepsOneAndADeletedPlaylistIsIgnored() {
        val pins = PinnedPlaylists(listOf("gone")).setting("a", pinned = true).setting("a", pinned = true)
        assertEquals(listOf("gone", "a"), pins.ids)
        assertEquals(listOf("a", "b", "c"), pins.order())
    }

    @Test
    fun pinsBelongToOneAccount() {
        val store = InMemoryKeyValueStore()
        PinnedPlaylists(listOf("a", "b")).save(store, account = "a1")
        assertEquals(listOf("a", "b"), PinnedPlaylists.load(store, account = "a1").ids)
        assertTrue(PinnedPlaylists.load(store, account = "a2").ids.isEmpty())
        PinnedPlaylists.clear(store, account = "a1")
        assertTrue(PinnedPlaylists.load(store, account = "a1").ids.isEmpty())
    }
}
