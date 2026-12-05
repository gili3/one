package app.jarrabt.data

import com.google.firebase.FirebaseNetworkException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UploadLogicTest {
    @Test fun workNameIsPerPlaceAndUser() {
        assertEquals("exp-upload_p1_u1", uploadWorkName("p1", "u1"))
        assertFalse(uploadWorkName("p1", "u1") == uploadWorkName("p1", "u2"))
    }

    @Test fun networkProblemsAreTransient() {
        assertTrue(isTransientUploadError(IOException("reset")))
        assertTrue(isTransientUploadError(FirebaseNetworkException("offline")))
    }

    @Test fun logicErrorsAreFinal() {
        assertFalse(isTransientUploadError(IllegalStateException("no profile")))
        assertFalse(isTransientUploadError(SecurityException("denied")))
    }

    @Test fun retriesStopAtTheLastAttempt() {
        val e = IOException("offline")
        assertTrue(shouldRetryUpload(0, e))
        assertTrue(shouldRetryUpload(MAX_UPLOAD_ATTEMPTS - 2, e))
        assertFalse(shouldRetryUpload(MAX_UPLOAD_ATTEMPTS - 1, e))
        assertFalse(shouldRetryUpload(0, IllegalStateException("x")))
    }
}
