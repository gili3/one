package app.jarrabt.data

/** Status filter of the admin «البلاغات» tab (design page 10): مفتوحة · تمت المعالجة · الكل. */
enum class ReportFilter { OPEN, PROCESSED, ALL }

val OPEN_REPORT_STATUSES = listOf("new", "in_review")
val CLOSED_REPORT_STATUSES = listOf("resolved", "rejected")

/** Notes written with a report decision; they are keys, the UI shows localized text for them. */
const val REPORT_NOTE_HIDDEN = "content hidden"
const val REPORT_NOTE_BANNED = "author banned"

/** Statuses to query for [filter]; null means no status condition (all reports). */
fun reportStatuses(filter: ReportFilter): List<String>? = when (filter) {
    ReportFilter.OPEN -> OPEN_REPORT_STATUSES
    ReportFilter.PROCESSED -> CLOSED_REPORT_STATUSES
    ReportFilter.ALL -> null
}

fun isReportOpen(status: String): Boolean = status in OPEN_REPORT_STATUSES

/** How a report ended (or that it has not): drives the badge on processed cards. */
enum class ReportOutcome { OPEN, HIDDEN, BANNED, RESOLVED, DISMISSED }

fun reportOutcome(status: String, note: String): ReportOutcome = when {
    isReportOpen(status) -> ReportOutcome.OPEN
    status == "rejected" -> ReportOutcome.DISMISSED
    note == REPORT_NOTE_HIDDEN -> ReportOutcome.HIDDEN
    note == REPORT_NOTE_BANNED -> ReportOutcome.BANNED
    else -> ReportOutcome.RESOLVED
}

enum class ReportAction { RESOLVE, DISMISS, HIDE, BAN }

/**
 * Actions offered on a report card. Closed reports offer none. Hiding applies to experiences and comments whose content can still be read;
 * banning needs the `users.ban` permission and a known author (for a reported user the author is that user).
 */
fun reportActions(
    status: String, targetType: String, targetReadable: Boolean, hasAuthor: Boolean, canBan: Boolean,
    lockedByOther: Boolean = false,
): List<ReportAction> {
    if (!isReportOpen(status) || lockedByOther) return emptyList()
    return buildList {
        add(ReportAction.RESOLVE)
        add(ReportAction.DISMISS)
        if (targetReadable && (targetType == "experience" || targetType == "comment")) add(ReportAction.HIDE)
        if (canBan && hasAuthor) add(ReportAction.BAN)
    }
}

/** A new report can be taken («استلام البلاغ»): it then belongs to one moderator and others cannot decide it. */
fun canClaimReport(status: String, lockedByOther: Boolean = false): Boolean = status == "new" && !lockedByOther

/** In review by another moderator: the card offers no actions to this user (the server refuses them too). */
fun isReportLockedByOther(status: String, handledBy: String, myUid: String?): Boolean =
    status == "in_review" && handledBy.isNotEmpty() && handledBy != myUid
