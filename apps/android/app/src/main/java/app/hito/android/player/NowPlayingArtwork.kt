package app.hito.android.player

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object NowPlayingArtwork {
    private const val EDGE = 512
    private const val QUALITY = 90

    suspend fun encode(cover: Bitmap): ByteArray = withContext(Dispatchers.Default) {
        val (width, height) = fitted(cover.width, cover.height)
        val shown = if (width == cover.width) cover else Bitmap.createScaledBitmap(cover, width, height, true)
        ByteArrayOutputStream().use { stream ->
            shown.compress(Bitmap.CompressFormat.JPEG, QUALITY, stream)
            stream.toByteArray()
        }
    }

    fun fitted(width: Int, height: Int): Pair<Int, Int> {
        val scale = EDGE.toDouble() / max(width, height)
        if (scale >= 1) return width to height
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }
}
