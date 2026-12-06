package app.jarrabt.user

import app.jarrabt.data.RateLimitedException
import com.google.firebase.functions.FirebaseFunctionsException.Code
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionErrorsTest {
    @Test fun rateLimitHasItsOwnMessage() =
        assertEquals(R.string.err_rate_limited, actionErrorFor(RateLimitedException("comments")))

    @Test fun otherFailuresStayGeneric() =
        assertEquals(R.string.err_action, actionErrorFor(IllegalStateException("x")))

    @Test fun maintenanceIsDistinguishedFromOtherUnavailable() {
        assertEquals(R.string.err_sug_maintenance, suggestionErrorFor(Code.UNAVAILABLE, "maintenance"))
        assertEquals(R.string.err_sug_generic, suggestionErrorFor(Code.UNAVAILABLE, null))
    }

    @Test fun suggestionCodesKeepTheirMessages() {
        assertEquals(R.string.err_sug_guest, suggestionErrorFor(Code.PERMISSION_DENIED, null))
        assertEquals(R.string.err_sug_limit, suggestionErrorFor(Code.RESOURCE_EXHAUSTED, null))
        assertEquals(R.string.err_sug_duplicate, suggestionErrorFor(Code.ALREADY_EXISTS, null))
    }
}
