package app.jarrabt.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

object ImageUtils {
    /** Decodes, honours EXIF rotation, downsizes to [maxSide] and re-encodes as JPEG. */
    fun compress(context: Context, uri: Uri, maxSide: Int = 1600, quality: Int = 80): ByteArray {
        val bmp = decodeUpright(context, uri, maxSide)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    /** Avatar: upright, centre-cropped to a square, scaled to [side] px and re-encoded as JPEG (a few tens of KB). */
    fun compressSquare(context: Context, uri: Uri, side: Int = 512, quality: Int = 85): ByteArray {
        val src = decodeUpright(context, uri, side * 2)
        val edge = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - edge) / 2, (src.height - edge) / 2, edge, edge)
        val scaled = if (edge > side) Bitmap.createScaledBitmap(square, side, side, true) else square
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    /** Decodes [uri], applies EXIF rotation and downsizes so the longest side is at most [maxSide]. */
    fun decodeUpright(context: Context, uri: Uri, maxSide: Int): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null when inJustDecodeBounds = true, so success is judged by the bounds, not the result.
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: Unit
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("open")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: throw IOException("decode")

        val rotation = resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
        val scale = maxSide.toFloat() / max(bmp.width, bmp.height)
        if (rotation != 0f || scale < 1f) {
            val m = Matrix()
            if (scale < 1f) m.postScale(scale, scale)
            if (rotation != 0f) m.postRotate(rotation)
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        return bmp
    }

    /**
     * Copies a picked image into the app cache and returns the file Uri. Photo-picker grants last only while the app process lives,
     * so an image kept as "use as is" is copied here and the form can still save it after the process was killed and restored.
     */
    fun copyToCache(context: Context, uri: Uri): Uri {
        val file = File(context.cacheDir, "pick_${UUID.randomUUID()}.jpg")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("open")
        input.use { src -> FileOutputStream(file).use { dst -> src.copyTo(dst) } }
        return Uri.fromFile(file)
    }

    /**
     * Crops the region (left, top, width, height — in [src] pixels) and scales it to [outW] x [outH].
     * The result is written to the app cache as a JPEG and returned as a file Uri, so the normal
     * [compress] path (and the rest of the save flow) works on it unchanged.
     */
    fun cropToFile(
        context: Context, src: Bitmap,
        left: Float, top: Float, width: Float, height: Float,
        outW: Int, outH: Int, quality: Int = 90,
    ): Uri {
        val l = left.roundToInt().coerceIn(0, src.width - 1)
        val t = top.roundToInt().coerceIn(0, src.height - 1)
        val r = (left + width).roundToInt().coerceIn(l + 1, src.width)
        val b = (top + height).roundToInt().coerceIn(t + 1, src.height)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, Rect(l, t, r, b), Rect(0, 0, outW, outH), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val file = File(context.cacheDir, "crop_${UUID.randomUUID()}.jpg")
        FileOutputStream(file).use { out.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        return Uri.fromFile(file)
    }

    /**
     * T19: deletes cache copies made by [copyToCache] / [cropToFile] that are older than [STALE_CACHE_MS]. Three days is far longer
     * than a form survives being restored after process death, so nothing in use is removed. Blocking IO: call off the main thread.
     */
    fun sweepCache(context: Context, now: Long = System.currentTimeMillis()) {
        context.cacheDir.listFiles()?.forEach { f ->
            if (isStaleCacheImage(f.name, f.lastModified(), now)) runCatching { f.delete() }
        }
    }
}

const val STALE_CACHE_MS = 3L * 24 * 60 * 60 * 1000

/** Only our own `pick_*.jpg` / `crop_*.jpg` files, and only once they are older than [STALE_CACHE_MS]. */
fun isStaleCacheImage(name: String, lastModified: Long, now: Long): Boolean =
    (name.startsWith("pick_") || name.startsWith("crop_")) && name.endsWith(".jpg") && now - lastModified > STALE_CACHE_MS
