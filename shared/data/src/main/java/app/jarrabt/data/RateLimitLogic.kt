package app.jarrabt.data

/**
 * T11: per-user limits on comments, likes, ratings and reports. The numbers MUST equal `limitMax`/`limitWindow` in firestore.rules
 * (firebase/tests/limits.sync.test.mjs fails when they differ); the rules are what enforces them, the app only follows them.
 */
data class LimitSpec(val kind: String, val max: Int, val windowSeconds: Long)

val COMMENT_LIMIT = LimitSpec("comments", max = 20, windowSeconds = 600)
val LIKE_LIMIT = LimitSpec("likes", max = 60, windowSeconds = 600)
val RATING_LIMIT = LimitSpec("ratings", max = 30, windowSeconds = 600)
val REPORT_LIMIT = LimitSpec("reports", max = 10, windowSeconds = 3600)

/**
 * A window counts as over only this long after its end by the phone's clock. The rules judge by the server's time: a phone running
 * ahead would otherwise open a new window the server still considers open and be refused. Inside the margin the app keeps counting
 * in the old window, which the rules accept while the maximum is not reached.
 */
const val LIMIT_CLOCK_MARGIN_MS = 60_000L

/** What the next create must write into its counter document. */
sealed interface LimitStep {
    /** A new window starts now (`start` = server time, `count` = 1). */
    data object Fresh : LimitStep
    /** The current window continues with this [count] (`start` unchanged). */
    data class Next(val count: Long) : LimitStep
    /** The maximum is reached in the current window: nothing is sent. */
    data object Blocked : LimitStep
}

/** [startMillis] and [count] are the stored counter (null when the user never used this kind); [nowMillis] is the phone's clock. */
fun nextLimitStep(spec: LimitSpec, startMillis: Long?, count: Long, nowMillis: Long): LimitStep {
    if (startMillis == null) return LimitStep.Fresh
    if (nowMillis >= startMillis + spec.windowSeconds * 1000 + LIMIT_CLOCK_MARGIN_MS) return LimitStep.Fresh
    return if (count >= spec.max) LimitStep.Blocked else LimitStep.Next(count + 1)
}

/** The counter says the user sent too many in this window; the UI shows its generic failure text. */
class RateLimitedException(val kind: String) : IllegalStateException("rate limited: $kind")
