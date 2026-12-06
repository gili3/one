package app.jarrabt.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Waits between attempts of a failed load: three retries after the first try (about 22 s in all). */
val LOAD_RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 15_000L)

/**
 * Runs [block]; on failure waits for each of [delaysMs] in turn and tries again. Returns the first success, or null once every
 * attempt failed. Cancellation is never swallowed.
 */
suspend fun <T> retryLoad(delaysMs: List<Long> = LOAD_RETRY_DELAYS_MS, block: suspend () -> T): T? {
    var attempt = 0
    while (true) {
        try {
            return block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (attempt >= delaysMs.size) return null
            delay(delaysMs[attempt++])
        }
    }
}
