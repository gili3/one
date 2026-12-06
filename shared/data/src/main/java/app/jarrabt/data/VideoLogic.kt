package app.jarrabt.data

/** T31: videos are shrunk before upload so a slow network sends less. Phone videos are often 1080p+ at a high bitrate. */
const val VIDEO_TARGET_SHORT_SIDE = 720

/** Bitrate asked of the H.264 encoder: good quality for a phone-sized 720p clip. */
const val VIDEO_TARGET_BITRATE = 2_500_000

/** A clip already small and no larger than the target is sent as it is: re-encoding it would only lose quality. */
const val VIDEO_SKIP_BELOW_BYTES = 8L * 1024 * 1024

/** The compression job stops after this long and the original is uploaded instead (so a stuck encoder never blocks a post). */
const val VIDEO_COMPRESS_TIMEOUT_MS = 10L * 60 * 1000

/**
 * Whether a clip of [width]x[height] and [sizeBytes] is worth re-encoding. Unknown dimensions (0) never block it: only a clip that is
 * both within the target resolution and small is left alone.
 */
fun videoNeedsCompression(width: Int, height: Int, sizeBytes: Long): Boolean {
    val shortSide = if (width > 0 && height > 0) minOf(width, height) else Int.MAX_VALUE
    return shortSide > VIDEO_TARGET_SHORT_SIDE || sizeBytes > VIDEO_SKIP_BELOW_BYTES
}

/** The short side to scale down to, or null when the clip is already within the target (never scales up). */
fun videoScaleTarget(width: Int, height: Int): Int? =
    if (width > 0 && height > 0 && minOf(width, height) > VIDEO_TARGET_SHORT_SIDE) VIDEO_TARGET_SHORT_SIDE else null

/** The re-encoded file replaces the original only when it exists and is really smaller; otherwise the original is uploaded. */
fun keepCompressedVideo(originalBytes: Long, compressedBytes: Long): Boolean = compressedBytes > 0 && compressedBytes < originalBytes

/**
 * T21: the poster images to store with the videos after a save. A newly uploaded video brings its own poster (which may be missing
 * when no frame could be read); a kept video keeps its old poster; no video, no poster. At most one, like the video itself.
 */
fun videoThumbsFor(keptVideos: List<String>, keptThumbs: List<String>, uploadedVideos: List<String>, uploadedThumbs: List<String>): List<String> {
    if (uploadedVideos.isNotEmpty()) return uploadedThumbs.take(1)
    return if (keptVideos.isNotEmpty()) keptThumbs.take(1) else emptyList()
}

/** Old posters that no longer belong to the experience once it is saved: removed with their video, or replaced by a new one. */
fun staleVideoThumbs(oldThumbs: List<String>, finalThumbs: List<String>): List<String> = oldThumbs.filter { it !in finalThumbs }

/** T21: the longest side of a video poster; enough for a phone-sized card and small to upload (a few tens of KB). */
const val VIDEO_POSTER_MAX_SIDE = 480

/** JPEG quality of the poster. */
const val VIDEO_POSTER_QUALITY = 80

/** The poster size for a frame of [width]x[height]: scaled down so the longer side is at most [maxSide], never up; null when the frame size is unusable. */
fun posterSize(width: Int, height: Int, maxSide: Int = VIDEO_POSTER_MAX_SIDE): Pair<Int, Int>? {
    if (width <= 0 || height <= 0 || maxSide <= 0) return null
    val longest = maxOf(width, height)
    if (longest <= maxSide) return width to height
    val scale = maxSide.toDouble() / longest
    return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
}
