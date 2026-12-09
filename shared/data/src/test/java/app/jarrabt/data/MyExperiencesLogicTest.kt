package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MyExperiencesLogicTest {
    private fun exp(status: String) = Experience(
        id = status, userId = "u", userName = "س", placeId = "p", placeName = "", lat = 0.0, lng = 0.0, text = "", photos = emptyList(),
        videos = emptyList(), rating = 4, visitDateMillis = 0, status = status, likeCount = 0, commentCount = 0, createdAtMillis = 0,
    )

    @Test fun statusMapsToState() {
        assertEquals(MyExperienceState.PUBLISHED, myExperienceState("approved"))
        assertEquals(MyExperienceState.REJECTED, myExperienceState("rejected"))
        assertEquals(MyExperienceState.HIDDEN, myExperienceState("hidden"))
        assertEquals(MyExperienceState.PENDING, myExperienceState("pending"))
        assertEquals(MyExperienceState.PENDING, myExperienceState("something-new"))
    }

    @Test fun reasonShownOnlyForRejectedAndTrimmed() {
        assertEquals("صورة غير مناسبة", visibleRejectReason("rejected", "  صورة غير مناسبة \n"))
        assertNull(visibleRejectReason("rejected", "   "))
        assertNull(visibleRejectReason("rejected", ""))
        assertNull(visibleRejectReason("approved", "سبب قديم"))
        assertNull(visibleRejectReason("pending", "سبب قديم"))
    }

    @Test fun banCodeIsNeverShown() {
        assertNull(visibleRejectReason("hidden", REASON_USER_BANNED))
        assertNull(visibleRejectReason("rejected", REASON_USER_BANNED))
    }

    @Test fun hiddenCannotBeEditedButEveryStateCanBeDeleted() {
        listOf("pending", "approved", "rejected").forEach { assertTrue(canEditMine(it)) }
        assertFalse(canEditMine("hidden"))
        listOf("pending", "approved", "rejected", "hidden").forEach { assertTrue(canDeleteMine(it)) }
    }

    @Test fun rejectedCountCountsOnlyRejected() {
        assertEquals(2, rejectedCount(listOf(exp("rejected"), exp("approved"), exp("rejected"), exp("hidden"), exp("pending"))))
        assertEquals(0, rejectedCount(emptyList()))
    }
}
