package app.hito.kit.plugins

import app.hito.kit.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchedServicesTests {
    private fun track(id: String): Track = Track(
        id = id,
        title = id,
        artist = "Fixture artist",
        durationMs = 1000,
        available = true,
        playsFromServices = false,
        liked = false
    )

    private fun result(id: String, song: String? = null, recording: Track? = null): PluginResult =
        PluginResult(id = id, title = id, artist = "Fixture artist", song = song, recording = recording)

    private fun connection(id: String, vararg capabilities: String): PluginConnection = PluginConnection(
        id = id,
        name = id,
        capabilities = capabilities.toList(),
        health = PluginConnection.Health.OK,
        revision = 1,
        checkedAt = null
    )

    @Test
    fun everyServiceFollowsTheSettingUntilTheListenerChooses() {
        assertFalse(SearchedServices().isOn("p1"))
        val on = SearchedServices(automatic = true)
        assertTrue(on.isOn("p1") && on.isOn("p2"))
        val without = on.turning("p1", on = false)
        assertFalse(without.isOn("p1"))
        assertTrue(without.isOn("p2"))
        val only = SearchedServices().turning("p1", on = true)
        assertTrue(only.isOn("p1"))
        assertFalse(only.isOn("p2"))
    }

    @Test
    fun servicesThatCanPlayComeFirst() {
        val ordered = SearchedServices.ordered(
            listOf(
                connection("titles", "search"),
                connection("covers", "artwork"),
                connection("audio", "search", "sources")
            )
        )
        assertEquals(listOf("audio", "titles"), ordered.map { it.id })
    }

    @Test
    fun aSongInTheLibraryOrAnEarlierServiceIsNotRepeated() {
        val shown = ShownSongs(library = listOf(track("r1")))
        val first = shown.unrepeated(
            listOf(
                result("a", song = "one", recording = track("r1")),
                result("b", song = "two"),
                result("c", song = "two"),
                result("d")
            )
        )
        assertEquals(listOf("b", "d"), first.map { it.id })
        val second = shown.unrepeated(
            listOf(
                result("e", song = "two"),
                result("f", song = "three", recording = track("r2")),
                result("g", recording = track("r2")),
                result("h")
            )
        )
        assertEquals(listOf("f", "h"), second.map { it.id })
    }

    @Test
    fun aResultTheListenerUsedStaysInItsList() {
        val shown = ShownSongs(library = listOf(track("r1")))
        val kept = shown.unrepeated(listOf(result("a", recording = track("r1")))) { it.id == "a" }
        assertEquals(listOf("a"), kept.map { it.id })
    }
}
