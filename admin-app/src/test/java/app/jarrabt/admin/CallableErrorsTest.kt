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

    @Test fun reportConflictsAreToldApart() {
        assertEquals(CallableFailure.REPORT_CLAIMED, classifyCallable(Code.FAILED_PRECONDITION, "claimed"))
        assertEquals(CallableFailure.REPORT_HANDLED, classifyCallable(Code.FAILED_PRECONDITION, "already_handled"))
        assertEquals(CallableFailure.PRECONDITION, classifyCallable(Code.FAILED_PRECONDITION, null))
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
}
