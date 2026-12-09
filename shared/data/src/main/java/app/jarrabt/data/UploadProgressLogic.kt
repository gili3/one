package app.jarrabt.data

import java.util.concurrent.ConcurrentHashMap

/** 0..100 for [done] of [total] bytes; 0 when the total is unknown or not positive, never above 100. */
fun progressPercent(done: Long, total: Long): Int {
    if (total <= 0L) return 0
    return (done.coerceIn(0L, total) * 100L / total).toInt()
}

/**
 * Batch 4: adds up the bytes confirmed so far over every file of one upload and reports `(done, total)` after each change.
 * Files report their own running byte count under a [key] (a retry that finds a file already uploaded reports it in full),
 * so the sum never goes backwards past a finished file and is clamped to [totalBytes]. Safe to call from several threads.
 */
class UploadProgress(val totalBytes: Long, private val report: (done: Long, total: Long) -> Unit) {
    private val perFile = ConcurrentHashMap<String, Long>()

    fun set(key: String, bytes: Long) {
        perFile[key] = bytes.coerceAtLeast(0L)
        report(done(), totalBytes)
    }

    fun done(): Long = perFile.values.sum().coerceAtMost(totalBytes)
}

/**
 * Limits how often progress is published (a notification update and a WorkManager write per byte chunk would be wasteful):
 * the first value, every change of the percentage after at least [minIntervalMs], and always 100 %.
 */
class ProgressThrottle(private val minIntervalMs: Long = 500L) {
    private var lastPercent = -1
    private var lastAt = 0L

    @Synchronized
    fun shouldPublish(percent: Int, nowMs: Long): Boolean {
        val publish = lastPercent < 0 || (percent == 100 && lastPercent != 100) || (percent != lastPercent && nowMs - lastAt >= minIntervalMs)
        if (publish) { lastPercent = percent; lastAt = nowMs }
        return publish
    }
}
