package app.jarrabt.admin

import com.google.firebase.functions.FirebaseFunctionsException.Code
import org.junit.Assert.assertEquals
import org.junit.Test

class CallableErrorsTest {
    @Test fun editedAfterOpeningIsStale() = assertEquals(CallableFailure.STALE, classifyCallable(Code.ABORTED, null))

    @Test fun reviewingOwnExperienceIsToldApartFromMissingPermission() {
        assertEquals(CallableFailure.SELF_REVIEW, classifyCallable(Code.PERMISSION_DENIED, "self_review"))
        assertEquals(CallableFailure.DENIED, classifyCallable(Code.PERMISSION_DENIED, null))
        assertEquals(CallableFailure.DENIED, classifyCallable(Code.PERMISSION_DENIED, "something_else"))
    }

    // T12: the staff callables answer `google_only` when staff sign-in is restricted to Google.
    @Test fun googleOnlyIsToldApartFromMissingPermission() {
        assertEquals(CallableFailure.GOOGLE_ONLY, classifyCallable(Code.PERMISSION_DENIED, "google_only"))
        assertEquals(CallableFailure.OTHER, classifyCallable(Code.UNAVAILABLE, "google_only"))
    }

    @Test fun reportConflictsAreToldApart() {
        assertEquals(CallableFailure.REPORT_CLAIMED, classifyCallable(Code.FAILED_PRECONDITION, "claimed"))
        assertEquals(CallableFailure.REPORT_HANDLED, classifyCallable(Code.FAILED_PRECONDITION, "already_handled"))
        assertEquals(CallableFailure.PRECONDITION, classifyCallable(Code.FAILED_PRECONDITION, null))
    }

    // T08: releaseReport says `not_in_review` when the report changed state meanwhile.
    @Test fun aReportThatIsNotInReviewIsToldApart() {
        assertEquals(CallableFailure.REPORT_NOT_IN_REVIEW, classifyCallable(Code.FAILED_PRECONDITION, "not_in_review"))
        assertEquals(CallableFailure.OTHER, classifyCallable(Code.UNAVAILABLE, "not_in_review"))
    }

    @Test fun detailsOnlyMatterForTheirOwnCode() {
        assertEquals(CallableFailure.OTHER, classifyCallable(Code.UNAVAILABLE, "claimed"))
        assertEquals(CallableFailure.STALE, classifyCallable(Code.ABORTED, "self_review"))
    }

    @Test fun notFoundAndUnknownCodes() {
        assertEquals(CallableFailure.NOT_FOUND, classifyCallable(Code.NOT_FOUND, null))
        assertEquals(CallableFailure.OTHER, classifyCallable(Code.INTERNAL, null))
    }

    @Test fun exceptionsWithoutACodeAreOther() {
        assertEquals(CallableFailure.OTHER, classifyCallable(IllegalStateException("x")))
        assertEquals(CallableFailure.OTHER, classifyCallable(null, null))
    }

    // T07: deletePlace refuses a place that is still referenced and says why in `details` (placeDeleteBlocker in cleanupLogic.ts).
    @Test fun placeDeleteRefusalsAreToldApart() {
        assertEquals(CallableFailure.PLACE_HAS_EXPERIENCES, classifyCallable(Code.FAILED_PRECONDITION, "has_experiences"))
        assertEquals(CallableFailure.PLACE_HAS_EVENTS, classifyCallable(Code.FAILED_PRECONDITION, "has_events"))
        assertEquals(CallableFailure.OTHER, classifyCallable(Code.UNAVAILABLE, "has_events")) // details only matter for their own code
    }
}
