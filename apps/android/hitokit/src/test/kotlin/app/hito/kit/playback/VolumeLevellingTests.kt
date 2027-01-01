package app.hito.kit.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeLevellingTests {
    @Test
    fun aLoudTrackIsTurnedDownByItsTag() {
        assertEquals(0.5f, VolumeLevelling.volume(-6.0206), 0.0001f)
        assertEquals(0.1f, VolumeLevelling.volume(-20.0), 0.0001f)
    }

    @Test
    fun aQuietOrUntaggedTrackKeepsItsVolume() {
        assertEquals(1f, VolumeLevelling.volume(null), 0f)
        assertEquals(1f, VolumeLevelling.volume(4.0), 0f)
        assertEquals(1f, VolumeLevelling.volume(Double.NaN), 0f)
    }

    @Test
    fun theChoiceIsOffUntilAnAccountTurnsItOn() {
        val store = InMemoryKeyValueStore()
        assertFalse(VolumeLevelling.enabled(store, "ana"))
        VolumeLevelling.setEnabled(true, store, "ana")
        assertTrue(VolumeLevelling.enabled(store, "ana"))
        assertFalse(VolumeLevelling.enabled(store, "rui"))
        VolumeLevelling.clearPreference(store, "ana")
        assertFalse(VolumeLevelling.enabled(store, "ana"))
    }
}
