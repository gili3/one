package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceDraftLogicTest {
    @Test fun worthSavingNeedsRatingTextOrTag() {
        assertFalse(isDraftWorthSaving(0, "", emptyList()))
        assertFalse(isDraftWorthSaving(0, "   \n", emptyList()))
        assertTrue(isDraftWorthSaving(3, "", emptyList()))
        assertTrue(isDraftWorthSaving(0, "مكان رائع", emptyList()))
        assertTrue(isDraftWorthSaving(0, "", listOf("quiet")))
    }

    @Test fun expiryAfterThirtyDays() {
        val now = 100L * 24 * 60 * 60 * 1000
        assertFalse(isDraftExpired(now - DRAFT_MAX_AGE_MS, now))
        assertTrue(isDraftExpired(now - DRAFT_MAX_AGE_MS - 1, now))
        assertTrue(isDraftExpired(0, now)) // never stamped
    }

    @Test fun keyIsPerAccountAndPlace() {
        assertEquals("draft_u1_p9", draftKey("u1", "p9"))
        assertFalse(draftKey("u1", "p9") == draftKey("u2", "p9"))
    }

    @Test fun sanitizeKeepsFormWithinLimits() {
        val d = sanitizeDraft(ExperienceDraft(rating = 9, text = "x".repeat(MAX_EXPERIENCE_TEXT + 50), tags = listOf("no-such-tag"), visitDateMillis = 5, savedAtMillis = 6))
        assertEquals(0, d.rating)
        assertEquals(MAX_EXPERIENCE_TEXT, d.text.length)
        assertTrue(d.tags.isEmpty())
        assertEquals(4, sanitizeDraft(ExperienceDraft(4, "ok", emptyList(), 1, 1)).rating)
    }
}
