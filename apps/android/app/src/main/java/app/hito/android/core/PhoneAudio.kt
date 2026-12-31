package app.hito.android.core

import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PhoneAudio {
    suspend fun plays(file: File): Boolean = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            (0 until extractor.trackCount).any { decodes(extractor.getTrackFormat(it)) }
        } catch (_: Exception) {
            false
        } finally {
            extractor.release()
        }
    }

    private fun decodes(format: MediaFormat): Boolean {
        val type = format.getString(MediaFormat.KEY_MIME) ?: return false
        if (!type.startsWith("audio/")) return false
        if (type == MediaFormat.MIMETYPE_AUDIO_RAW) return true
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) != null
    }
}
