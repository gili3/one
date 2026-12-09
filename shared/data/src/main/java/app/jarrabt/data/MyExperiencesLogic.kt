package app.jarrabt.data

/** Where one of the author's own experiences stands (batch 3 «تجاربي»). */
enum class MyExperienceState { PENDING, PUBLISHED, REJECTED, HIDDEN }

/** `rejectReason` written by `banUser` when it hides a banned account's content; a code, not a sentence for the author. */
const val REASON_USER_BANNED = "user_banned"

/** Maps the stored `status` to a state; anything unknown counts as still waiting for review. */
fun myExperienceState(status: String): MyExperienceState = when (status) {
    "approved" -> MyExperienceState.PUBLISHED
    "rejected" -> MyExperienceState.REJECTED
    "hidden" -> MyExperienceState.HIDDEN
    else -> MyExperienceState.PENDING
}

/**
 * The moderator's reason as the author may read it: only for a rejected experience, trimmed, never blank, and never the
 * internal ban code (a hidden experience is explained by its own note instead).
 */
fun visibleRejectReason(status: String, reason: String): String? {
    if (myExperienceState(status) != MyExperienceState.REJECTED) return null
    val r = reason.trim()
    return r.takeIf { it.isNotEmpty() && it != REASON_USER_BANNED }
}

/** An edit goes back to review, so it is offered for pending, published and rejected ones; a hidden one is the administration's decision. */
fun canEditMine(status: String): Boolean = myExperienceState(status) != MyExperienceState.HIDDEN

/** Deleting stays open in every state: the rules let the owner delete their own document whatever its status (own data, own choice). */
@Suppress("UNUSED_PARAMETER")
fun canDeleteMine(status: String): Boolean = true

/** How many of [list] were not published (rejected): the profile uses it to point the author at «تجاربي». */
fun rejectedCount(list: List<Experience>): Int = list.count { myExperienceState(it.status) == MyExperienceState.REJECTED }
