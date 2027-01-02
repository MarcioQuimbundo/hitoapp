package app.hito.kit.playback

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

data class CoverTone(val hue: Double, val chroma: Double) {
    val room: Int
        get() {
            val angle = hue * PI / 180
            val strength = min(ROOM_CHROMA, chroma)
            val a = strength * cos(angle)
            val b = strength * sin(angle)
            val l = (ROOM_LIGHTNESS + 0.3963377774 * a + 0.2158037573 * b).pow(3)
            val m = (ROOM_LIGHTNESS - 0.1055613458 * a - 0.0638541728 * b).pow(3)
            val s = (ROOM_LIGHTNESS - 0.0894841775 * a - 1.291485548 * b).pow(3)
            val red = encode(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s)
            val green = encode(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s)
            val blue = encode(-0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s)
            return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
        }

    private class Sum {
        var a = 0.0
        var b = 0.0
        var count = 0

        val strength: Double get() = hypot(a, b)

        fun add(a: Double, b: Double, count: Int) {
            this.a += a
            this.b += b
            this.count += count
        }
    }

    companion object {
        const val EDGE: Int = 24
        val NEUTRAL: CoverTone = CoverTone(hue = 0.0, chroma = 0.0)

        private const val BINS = 36
        private const val COLOURFUL = 0.03
        private const val ENOUGH = 0.05
        private const val ROOM_LIGHTNESS = 0.32
        private const val ROOM_CHROMA = 0.07

        fun of(pixels: IntArray): CoverTone {
            val bins = List(BINS) { Sum() }
            var coloured = 0
            for (pixel in pixels) {
                if (pixel ushr 24 < 128) continue
                val (a, b) = opponents(pixel)
                if (hypot(a, b) < COLOURFUL) continue
                val turn = (atan2(b, a) / (2 * PI) + 1) % 1.0
                bins[min(BINS - 1, (turn * BINS).toInt())].add(a, b, 1)
                coloured += 1
            }
            if (coloured == 0 || coloured < pixels.size * ENOUGH) return NEUTRAL
            val best = bins.indices.map { at ->
                Sum().apply {
                    for (near in listOf(at + BINS - 1, at, at + 1)) {
                        val bin = bins[near % BINS]
                        add(bin.a, bin.b, bin.count)
                    }
                }
            }.maxBy { it.strength }
            val degrees = atan2(best.b, best.a) * 180 / PI
            return CoverTone(
                hue = if (degrees < 0) degrees + 360 else degrees,
                chroma = best.strength / best.count
            )
        }

        private fun opponents(pixel: Int): Pair<Double, Double> {
            val r = decode(pixel shr 16 and 0xFF)
            val g = decode(pixel shr 8 and 0xFF)
            val b = decode(pixel and 0xFF)
            val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
            val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
            val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
            return Pair(
                1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
                0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s
            )
        }

        private fun decode(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }

        private fun encode(linear: Double): Int {
            val value = linear.coerceIn(0.0, 1.0)
            val encoded = if (value <= 0.0031308) value * 12.92 else 1.055 * value.pow(1 / 2.4) - 0.055
            return (encoded * 255).roundToInt()
        }
    }
}
