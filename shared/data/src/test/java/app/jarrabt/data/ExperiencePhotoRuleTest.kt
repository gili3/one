package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperiencePhotoRuleTest {
    @Test fun noPhotoIsNotEnough() {
        assertFalse(hasRequiredPhotos(0))
    }

    @Test fun oneToSixPhotosPass() {
        assertTrue((1..MAX_EXPERIENCE_PHOTOS).all { hasRequiredPhotos(it) })
    }

    @Test fun theMinimumMatchesTheRules() {
        assertEquals(1, MIN_EXPERIENCE_PHOTOS) // firestore.rules: d.photos.size() >= 1
    }
}
