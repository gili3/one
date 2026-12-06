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

    @Test fun uploadKeyIsStablePerJobAndDistinctBetweenJobs() {
        assertEquals(uploadKeyFor("p1_u1_1000"), uploadKeyFor("p1_u1_1000"))
        assertFalse(uploadKeyFor("p1_u1_1000") == uploadKeyFor("p1_u1_1001"))
        assertTrue(Regex("[0-9a-f]{32}").matches(uploadKeyFor("p1_u1_1000")))
    }

    @Test fun fileNamesAreStableAndMatchTheStorageRule() {
        val key = uploadKeyFor("job")
        assertEquals("${key}_p0.jpg", uploadFileName(key, 'p', 0))
        assertEquals("${key}_v1.mp4", uploadFileName(key, 'v', 1))
        val rule = Regex("[A-Za-z0-9_-]{1,64}\\.(jpg|jpeg|png|webp|mp4)") // storage.rules experiences/{uid}/{expId}/{fileName}
        assertTrue(rule.matches(uploadFileName(key, 'p', 5)))
        assertTrue(rule.matches(uploadFileName(key, 'v', 0)))
        assertEquals("${key}_t0.jpg", uploadFileName(key, 't', 0))
        assertTrue(rule.matches(uploadFileName(key, 't', 0)))
    }

    @Test fun fiveRetriesProduceTheSameFileNamesSoNothingIsDuplicated() {
        val names = (1..MAX_UPLOAD_ATTEMPTS).map { uploadFileName(uploadKeyFor("p1_u1_1000"), 'p', 0) }.toSet()
        assertEquals(1, names.size)
    }

    @Test fun videoSizeMustBeStrictlyBelowTheStorageRuleLimit() {
        assertTrue(isVideoSizeAllowed(MAX_EXPERIENCE_VIDEO_BYTES - 1))
        assertFalse(isVideoSizeAllowed(MAX_EXPERIENCE_VIDEO_BYTES)) // storage.rules: size < 50 MB
        assertFalse(isVideoSizeAllowed(MAX_EXPERIENCE_VIDEO_BYTES + 1))
        assertFalse(isVideoSizeAllowed(null))
        assertFalse(isVideoSizeAllowed(0))
        assertTrue(isVideoSizeAllowed(50_000_000L)) // a "50 MB" video as phones report it (decimal) still fits
    }
}
