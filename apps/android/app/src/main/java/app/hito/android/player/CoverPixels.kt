package app.hito.android.player

import android.graphics.Bitmap
import app.hito.kit.playback.CoverTone

internal fun coverTone(cover: Bitmap): CoverTone {
    val edge = CoverTone.EDGE
    val small = Bitmap.createScaledBitmap(cover, edge, edge, true)
    val pixels = IntArray(edge * edge)
    small.getPixels(pixels, 0, edge, 0, 0, edge, edge)
    if (small !== cover) small.recycle()
    return CoverTone.of(pixels)
}
