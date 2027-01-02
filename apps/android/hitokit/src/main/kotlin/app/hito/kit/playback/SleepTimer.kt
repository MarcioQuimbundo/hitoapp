package app.hito.kit.playback

import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SleepTimer(val choice: Choice, now: ElapsedTime) {
    sealed interface Choice {
        data class Minutes(val count: Int) : Choice
        data object EndOfTrack : Choice
    }

    sealed interface Step {
        data class Wait(val duration: Duration) : Step
        data class Fade(val level: Double) : Step
        data object Stop : Step
    }

    private val endsAt: ElapsedTime? = (choice as? Choice.Minutes)?.let { now + it.count.minutes }

    fun step(at: ElapsedTime): Step? {
        val left = (endsAt ?: return null) - at
        return when {
            left <= Duration.ZERO -> Step.Stop
            left <= FADE -> Step.Fade(left / FADE)
            else -> Step.Wait(left - FADE)
        }
    }

    fun status(at: ElapsedTime): String {
        val left = (endsAt ?: return "Stops after this track") - at
        return "${ceil(left / 1.minutes).toInt().coerceAtLeast(1)} min left"
    }

    companion object {
        val FADE: Duration = 30.seconds
        val choices: List<Choice> = listOf(15, 30, 45, 60).map { Choice.Minutes(it) } + Choice.EndOfTrack

        fun label(choice: Choice): String = when (choice) {
            is Choice.Minutes -> "${choice.count} minutes"
            Choice.EndOfTrack -> "End of this track"
        }
    }
}
