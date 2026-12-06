package app.jarrabt.user

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import app.jarrabt.data.VIDEO_COMPRESS_TIMEOUT_MS
import app.jarrabt.data.VIDEO_TARGET_BITRATE
import app.jarrabt.data.keepCompressedVideo
import app.jarrabt.data.videoNeedsCompression
import app.jarrabt.data.videoScaleTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/**
 * T31: shrinks a staged video (H.264, at most 720p on the short side, ~2.5 Mbit/s) before it is uploaded.
 *
 * It only ever helps: any failure, a timeout, or a result that is not smaller leaves the original to be uploaded. The outcome is
 * remembered in the job folder (`<name>.c.mp4` = use this, `<name>.keep` = use the original), so a retry of the upload never
 * encodes twice and keeps the same file, which the resumable upload session depends on.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object VideoCompressor {

    /** The file to upload for the staged [original]: its compressed copy, or [original] itself. */
    suspend fun prepare(context: Context, original: File): File {
        val dir = original.parentFile ?: return original
        val done = File(dir, original.nameWithoutExtension + ".c.mp4")
        val keep = File(dir, original.nameWithoutExtension + ".keep")
        if (done.exists() && done.length() > 0) return done
        if (keep.exists() || !original.exists()) return original

        val (width, height) = withContext(Dispatchers.IO) { dimensions(original) }
        if (!videoNeedsCompression(width, height, original.length())) { keep.safeCreate(); return original }

        val part = File(dir, original.nameWithoutExtension + ".c.part")
        part.delete()
        val ok = try {
            withTimeoutOrNull(VIDEO_COMPRESS_TIMEOUT_MS) { transform(context.applicationContext, original, part, videoScaleTarget(width, height)) } == true
        } catch (e: CancellationException) {
            part.delete() // the worker was stopped: nothing is remembered, the next attempt starts again
            throw e
        } catch (e: Exception) {
            CrashReport.record("VideoCompress", e)
            false
        }
        if (ok && keepCompressedVideo(original.length(), part.length()) && part.renameTo(done)) return done
        part.delete()
        keep.safeCreate()
        return original
    }

    private fun File.safeCreate() { runCatching { createNewFile() } }

    /** Display width and height (rotation applied), or 0x0 when they cannot be read. */
    private fun dimensions(file: File): Pair<Int, Int> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) h to w else w to h
        } catch (e: Exception) {
            0 to 0
        } finally {
            runCatching { r.release() }
        }
    }

    /** Runs the export on the main thread (Transformer needs a Looper) and reports whether it finished. */
    private suspend fun transform(context: Context, input: File, output: File, shortSide: Int?): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val encoder = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(VIDEO_TARGET_BITRATE).build())
                .setEnableFallback(true)
                .build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoder)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (cont.isActive) cont.resume(true) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        CrashReport.record("VideoCompress", exportException)
                        if (cont.isActive) cont.resume(false)
                    }
                })
                .build()
            val effects = if (shortSide != null) Effects(emptyList(), listOf(Presentation.createForShortSide(shortSide))) else Effects.EMPTY
            val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(input))).setEffects(effects).build()
            // Transformer must be used from the thread that built it, including cancel().
            cont.invokeOnCancellation { Handler(Looper.getMainLooper()).post { runCatching { transformer.cancel() } } }
            transformer.start(item, output.absolutePath)
        }
    }
}
