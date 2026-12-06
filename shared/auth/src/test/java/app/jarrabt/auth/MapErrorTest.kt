package app.jarrabt.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import org.junit.Assert.assertEquals
import org.junit.Test

class MapErrorTest {
    private fun auth(code: String) = FirebaseAuthException(code, "msg")

    @Test fun ourOwnExceptionsKeepTheirMessages() {
        assertEquals(R.string.err_weak, mapError(ValidationException(R.string.err_weak)))
        assertEquals(R.string.err_google_unconfigured, mapError(GoogleNotConfiguredException()))
    }

    @Test fun networkProblems() {
        assertEquals(R.string.err_network, mapError(FirebaseNetworkException("offline")))
    }

    @Test fun knownAuthCodes() {
        assertEquals(R.string.err_guest_disabled, mapError(auth("ERROR_OPERATION_NOT_ALLOWED")))
        assertEquals(R.string.err_disabled, mapError(auth("ERROR_USER_DISABLED")))
        assertEquals(R.string.err_exists, mapError(auth("ERROR_EMAIL_ALREADY_IN_USE")))
        assertEquals(R.string.err_weak, mapError(auth("ERROR_WEAK_PASSWORD")))
        assertEquals(R.string.err_email, mapError(auth("ERROR_INVALID_EMAIL")))
        assertEquals(R.string.err_too_many, mapError(auth("ERROR_TOO_MANY_REQUESTS")))
    }

    @Test fun otherAuthCodesAreWrongCredentials() {
        assertEquals(R.string.err_credentials, mapError(auth("ERROR_WRONG_PASSWORD")))
        assertEquals(R.string.err_credentials, mapError(auth("ERROR_SOMETHING_NEW")))
    }

    @Test fun unknownFailuresAreGeneric() {
        assertEquals(R.string.err_generic, mapError(IllegalStateException("x")))
    }
}
