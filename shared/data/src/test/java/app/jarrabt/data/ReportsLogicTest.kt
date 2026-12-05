package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportsLogicTest {
    @Test fun filtersMapToStatuses() {
        assertEquals(listOf("new", "in_review"), reportStatuses(ReportFilter.OPEN))
        assertEquals(listOf("resolved", "rejected"), reportStatuses(ReportFilter.PROCESSED))
        assertNull(reportStatuses(ReportFilter.ALL))
    }

    @Test fun outcomeFollowsStatusAndNote() {
        assertEquals(ReportOutcome.OPEN, reportOutcome("new", ""))
        assertEquals(ReportOutcome.OPEN, reportOutcome("in_review", ""))
        assertEquals(ReportOutcome.DISMISSED, reportOutcome("rejected", ""))
        assertEquals(ReportOutcome.HIDDEN, reportOutcome("resolved", REPORT_NOTE_HIDDEN))
        assertEquals(ReportOutcome.BANNED, reportOutcome("resolved", REPORT_NOTE_BANNED))
        assertEquals(ReportOutcome.RESOLVED, reportOutcome("resolved", ""))
    }

    @Test fun closedReportsOfferNoActions() {
        assertTrue(reportActions("resolved", "comment", true, true, true).isEmpty())
        assertTrue(reportActions("rejected", "user", true, true, true).isEmpty())
    }

    @Test fun commentReportOffersHideAndBanWhenAllowed() {
        assertEquals(
            listOf(ReportAction.RESOLVE, ReportAction.DISMISS, ReportAction.HIDE, ReportAction.BAN),
            reportActions("new", "comment", true, true, true),
        )
        assertEquals(
            listOf(ReportAction.RESOLVE, ReportAction.DISMISS, ReportAction.HIDE),
            reportActions("new", "comment", true, true, canBan = false),
        )
    }

    @Test fun userReportHasNoHideButCanBan() {
        assertEquals(listOf(ReportAction.RESOLVE, ReportAction.DISMISS, ReportAction.BAN), reportActions("new", "user", true, true, true))
    }

    @Test fun missingTargetOrAuthorRemovesHideAndBan() {
        assertEquals(listOf(ReportAction.RESOLVE, ReportAction.DISMISS), reportActions("new", "experience", false, false, true))
        assertEquals(listOf(ReportAction.RESOLVE, ReportAction.DISMISS), reportActions("new", "place", true, false, true))
    }

    @Test fun reportInReviewByAnotherModeratorOffersNoActions() {
        assertTrue(reportActions("in_review", "comment", true, true, true, lockedByOther = true).isEmpty())
        assertEquals(listOf(ReportAction.RESOLVE, ReportAction.DISMISS), reportActions("in_review", "place", true, false, true, lockedByOther = false))
    }

    @Test fun lockedByOtherOnlyWhenInReviewAndHeldBySomeoneElse() {
        assertTrue(isReportLockedByOther("in_review", "m1", "m2"))
        assertTrue(isReportLockedByOther("in_review", "m1", null))
        assertFalse(isReportLockedByOther("in_review", "m1", "m1"))
        assertFalse(isReportLockedByOther("in_review", "", "m2"))
        assertFalse(isReportLockedByOther("new", "m1", "m2"))
        assertFalse(isReportLockedByOther("resolved", "m1", "m2"))
    }

    @Test fun onlyNewReportsCanBeClaimed() {
        assertTrue(canClaimReport("new"))
        assertFalse(canClaimReport("in_review"))
        assertFalse(canClaimReport("resolved"))
        assertFalse(canClaimReport("new", lockedByOther = true))
    }
}
