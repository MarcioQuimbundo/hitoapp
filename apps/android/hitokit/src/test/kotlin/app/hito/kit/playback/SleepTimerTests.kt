package app.hito.kit.playback

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SleepTimerTests {
    private val start = ElapsedTime(Duration.ZERO)

    @Test
    fun theLastHalfMinuteFadesAndThenTheMusicStops() {
        val timer = SleepTimer(SleepTimer.Choice.Minutes(15), start)
        assertEquals(SleepTimer.Step.Wait(870.seconds), timer.step(start))
        assertEquals(SleepTimer.Step.Fade(1.0), timer.step(start + 870.seconds))
        assertEquals(SleepTimer.Step.Fade(0.5), timer.step(start + 885.seconds))
        assertEquals(SleepTimer.Step.Stop, timer.step(start + 900.seconds))
        assertEquals(SleepTimer.Step.Stop, timer.step(start + 5000.seconds))
    }

    @Test
    fun theEndOfATrackIsNotATime() {
        val timer = SleepTimer(SleepTimer.Choice.EndOfTrack, start)
        assertNull(timer.step(start + 5000.seconds))
        assertEquals("Stops after this track", timer.status(start))
    }

    @Test
    fun theTimeLeftReadsInWholeMinutes() {
        val timer = SleepTimer(SleepTimer.Choice.Minutes(30), start)
        assertEquals("30 min left", timer.status(start))
        assertEquals("29 min left", timer.status(start + 61.seconds))
        assertEquals("1 min left", timer.status(start + 1799.seconds))
        assertEquals("1 min left", timer.status(start + 1900.seconds))
    }

    @Test
    fun theChoicesMatchTheWeb() {
        assertEquals(
            listOf("15 minutes", "30 minutes", "45 minutes", "60 minutes", "End of this track"),
            SleepTimer.choices.map(SleepTimer::label)
        )
    }
}
