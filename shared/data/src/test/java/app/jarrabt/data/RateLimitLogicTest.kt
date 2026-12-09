package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RateLimitLogicTest {
    private val spec = LimitSpec("comments", max = 3, windowSeconds = 600)
    private val start = 1_000_000L
    private val min = 60_000L

    @Test fun firstUseStartsAFreshWindow() {
        assertEquals(LimitStep.Fresh, nextLimitStep(spec, null, 0, start))
    }

    @Test fun countsUpInsideTheWindowUntilTheMaximum() {
        assertEquals(LimitStep.Next(2), nextLimitStep(spec, start, 1, start + min))
        assertEquals(LimitStep.Next(3), nextLimitStep(spec, start, 2, start + 5 * min))
        assertEquals(LimitStep.Blocked, nextLimitStep(spec, start, 3, start + 5 * min))
    }

    @Test fun aNewWindowOpensOnlyAfterTheClockMargin() {
        val end = start + 10 * min
        assertEquals(LimitStep.Blocked, nextLimitStep(spec, start, 3, end)) // the window is over, but not yet beyond the margin
        assertEquals(LimitStep.Blocked, nextLimitStep(spec, start, 3, end + LIMIT_CLOCK_MARGIN_MS - 1))
        assertEquals(LimitStep.Fresh, nextLimitStep(spec, start, 3, end + LIMIT_CLOCK_MARGIN_MS))
    }

    @Test fun insideTheMarginTheOldWindowKeepsCountingWhileThereIsRoom() {
        assertEquals(LimitStep.Next(2), nextLimitStep(spec, start, 1, start + 10 * min + 1))
    }

    @Test fun limitsMatchWhatTheProductPromises() {
        assertEquals(listOf("comments" to 20, "likes" to 60, "ratings" to 30, "reports" to 10), listOf(COMMENT_LIMIT, LIKE_LIMIT, RATING_LIMIT, REPORT_LIMIT).map { it.kind to it.max })
        assertEquals(listOf(600L, 600L, 600L, 3600L), listOf(COMMENT_LIMIT, LIKE_LIMIT, RATING_LIMIT, REPORT_LIMIT).map { it.windowSeconds })
    }
}
