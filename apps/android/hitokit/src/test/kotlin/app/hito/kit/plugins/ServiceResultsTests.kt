package app.hito.kit.plugins

import app.hito.kit.library.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceResultsTests {
    private val first = ServiceResults.Key(plugin = "p1", result = "a")
    private val second = ServiceResults.Key(plugin = "p1", result = "b")

    private fun track(id: String, available: Boolean = true): Track = Track(
        id = id,
        title = id,
        artist = "Fixture artist",
        durationMs = 1000,
        available = available,
        playsFromServices = false,
        liked = false
    )

    @Test
    fun aResultIsAddedOnceThenPlaysFromTheLibrary() {
        assertEquals(ServiceResults.Play.Add, ServiceResults().play(first, playing = null))
        val results = ServiceResults().saving(track("r1"), first)
        assertEquals("r1", results.track(first)?.id)
        assertEquals(ServiceResults.Play.Start(track("r1")), results.play(first, playing = "r2"))
        assertEquals(ServiceResults.Play.Add, results.play(second, playing = "r2"))
    }

    @Test
    fun thePlayingResultPausesInsteadOfStartingOver() {
        assertFalse(ServiceResults().isCurrent(first, playing = null))
        val results = ServiceResults().saving(track("r1"), first)
        assertTrue(results.isCurrent(first, playing = "r1"))
        assertEquals(ServiceResults.Play.Toggle, results.play(first, playing = "r1"))
        assertFalse(results.isCurrent(second, playing = "r1"))
    }

    @Test
    fun aSavedResultWithoutASourceAsksTheServiceAgain() {
        val results = ServiceResults().saving(track("r1", available = false), first)
        assertEquals(ServiceResults.Play.Add, results.play(first, playing = null))
    }

    @Test
    fun onlyTheLatestChoiceMayStart() {
        val results = ServiceResults().choosing(first).choosing(second)
        assertFalse(results.isChosen(first))
        assertTrue(results.isChosen(second))
    }

    @Test
    fun aReasonStaysOnItsOwnResultUntilTheNextTry() {
        val results = ServiceResults().explaining("Try again.", first)
        assertEquals("Try again.", results.note(first))
        assertNull(results.note(second))
        assertNull(results.choosing(first).note(first))
    }

    @Test
    fun theSameResultFromAnotherServiceIsAnotherResult() {
        val results = ServiceResults().saving(track("r1"), first)
        assertNull(results.track(ServiceResults.Key(plugin = "p2", result = "a")))
    }

    @Test
    fun aTrackTheLibraryAlreadyHasPlaysWithoutBeingAddedAgain() {
        val results = ServiceResults().knowing(
            listOf(
                PluginResult(id = "a", title = "a", artist = "Fixture artist", recording = track("r1")),
                PluginResult(id = "b", title = "b", artist = "Fixture artist")
            ),
            plugin = "p1"
        )
        assertEquals(ServiceResults.Play.Start(track("r1")), results.play(first, playing = null))
        assertEquals(ServiceResults.Play.Add, results.play(second, playing = null))
        assertFalse(results.wasUsed(first))
        val chosen = results.choosing(first)
        assertTrue(chosen.wasUsed(first))
        assertFalse(chosen.startingSearch().wasUsed(first))
        assertEquals("r1", chosen.startingSearch().track(first)?.id)
    }
}
