package app.jarrabt.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnalyticsLogicTest {
    @Test fun searchTextIsOnlyBucketed() {
        assertEquals("empty", searchLengthBucket("   "))
        assertEquals("short", searchLengthBucket("قهو"))
        assertEquals("medium", searchLengthBucket("مقهى جيد"))
        assertEquals("long", searchLengthBucket("مطعم مأكولات بحرية قرب النيل"))
    }

    @Test fun paramNamesFollowFirebaseRules() {
        assertEquals("place_id", validParamName("place_id"))
        assertNull(validParamName(""))
        assertNull(validParamName("1abc"))
        assertNull(validParamName("a-b"))
        assertNull(validParamName("a".repeat(MAX_PARAM_NAME + 1)))
    }

    @Test fun eventNamesAreValidFirebaseNames() {
        listOf(AnalyticsEvent.SEARCH, AnalyticsEvent.PLACE_OPEN, AnalyticsEvent.EXPERIENCE_SUBMIT, AnalyticsEvent.UPLOAD_OK, AnalyticsEvent.UPLOAD_FAILED)
            .forEach { assertEquals(it, validParamName(it)) }
    }
}
