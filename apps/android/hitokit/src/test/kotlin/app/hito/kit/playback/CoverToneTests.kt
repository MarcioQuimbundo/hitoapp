package app.hito.kit.playback

import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverToneTests {
    private fun cover(vararg parts: Pair<Int, Int>): IntArray =
        parts.flatMap { (count, rgb) -> List(count) { (0xFF shl 24) or rgb } }.toIntArray()

    @Test
    fun theColourCoveringMostOfThePictureWins() {
        val tone = CoverTone.of(cover(200 to 0xFFFFFF, 300 to 0xB4281E, 76 to 0x145AC8))
        assertTrue(tone.hue in 20.0..40.0)
        assertTrue(tone.chroma > 0.1)
    }

    @Test
    fun aGreyCoverOrASpeckOfColourStaysNeutral() {
        assertEquals(CoverTone.NEUTRAL, CoverTone.of(cover(576 to 0x5A5A5A)))
        assertEquals(CoverTone.NEUTRAL, CoverTone.of(cover(560 to 0x0A0A0A, 16 to 0xFA1414)))
        assertEquals(CoverTone.NEUTRAL, CoverTone.of(intArrayOf()))
    }

    @Test
    fun textKeepsItsContrastOnEveryRoom() {
        for (text in listOf(0xA3A29C, 0xE5B567, 0x8FA2FF)) {
            for (hue in 0 until 360 step 5) {
                val room = CoverTone(hue.toDouble(), 0.3).room
                assertTrue((luminance(text) + 0.05) / (luminance(room) + 0.05) >= 4.5)
            }
        }
    }

    private fun luminance(rgb: Int): Double {
        val (r, g, b) = listOf(16, 8, 0).map { shift ->
            val unit = (rgb shr shift and 0xFF) / 255.0
            if (unit <= 0.03928) unit / 12.92 else ((unit + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
