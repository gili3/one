package app.jarrabt.user

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import app.jarrabt.data.VIDEO_POSTER_QUALITY
import app.jarrabt.data.posterSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * T21: a small poster image of a video, uploaded with it so a card shows a picture before play (the list never downloads a video
 * just to draw it). The frame is read from the file already on the device, so it costs no network.
 *
 * The result is remembered next to the staged video (`<name>.t.jpg`), so a retry of the upload sends the very same bytes. Any failure
 * (no readable frame, a codec the platform cannot decode) gives null and the video is simply posted without a poster.
 */
object VideoThumbnail {

    /** JPEG bytes of the poster for the staged [original] (read from [source], its upload copy), or null. */
    suspend fun prepare(original: File, source: File = original): ByteArray? = withContext(Dispatchers.IO) {
        val dir = original.parentFile ?: return@withContext null
        val cached = File(dir, original.nameWithoutExtension + ".t.jpg")
        runCatching { if (cached.exists() && cached.length() > 0) return@withContext cached.readBytes() }
        val bytes = extract(source) ?: return@withContext null
        runCatching { cached.writeBytes(bytes) } // best effort: only a retry benefits
        bytes
    }

    private fun extract(file: File): ByteArray? {
        if (!file.exists()) return null
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            // One second in avoids the black first frame many cameras record; a very short clip falls back to the start.
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0L) ?: return null
            val (w, h) = posterSize(frame.width, frame.height) ?: return null
            val scaled = if (w == frame.width && h == frame.height) frame else Bitmap.createScaledBitmap(frame, w, h, true)
            val out = ByteArrayOutputStream()
            val ok = scaled.compress(Bitmap.CompressFormat.JPEG, VIDEO_POSTER_QUALITY, out)
            if (scaled !== frame) scaled.recycle()
            frame.recycle()
            if (ok) out.toByteArray().takeIf { it.isNotEmpty() } else null
        } catch (e: Exception) {
            CrashReport.record("VideoThumbnail", e)
            null
        } finally {
            runCatching { r.release() }
        }
    }
}
