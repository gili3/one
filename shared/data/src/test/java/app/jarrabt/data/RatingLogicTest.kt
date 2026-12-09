package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RatingLogicTest {
    @Test fun starsMustBeOneToFive() {
        assertFalse(isValidStars(0))
        assertTrue((1..5).all { isValidStars(it) })
        assertFalse(isValidStars(6))
        assertFalse(isValidStars(-1))
    }

    @Test fun ratingIdIsPlaceAndUser() {
        assertEquals("place1_uid9", ratingDocId("place1", "uid9"))
    }

    @Test fun noStoredRatingMeansCreate() {
        assertEquals(RatingWrite.Create, ratingWriteFor(null, 4))
    }

    @Test fun sameStarsWritesNothing() {
        assertEquals(RatingWrite.None, ratingWriteFor(3, 3))
    }

    @Test fun differentStarsUpdates() {
        assertEquals(RatingWrite.Update, ratingWriteFor(3, 5))
        assertEquals(RatingWrite.Update, ratingWriteFor(5, 1))
    }

    @Test fun invalidStarsAreRefusedBeforeAnyWrite() {
        listOf(0, 6, -2).forEach { bad ->
            try { ratingWriteFor(null, bad); fail("expected $bad to be refused") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun ratingCounterUsesTheSharedLimitSpec() {
        assertEquals("ratings", RATING_LIMIT.kind)
        assertEquals(LimitStep.Next(2), nextLimitStep(RATING_LIMIT, 1_000_000L, 1, 1_060_000L))
        assertEquals(LimitStep.Blocked, nextLimitStep(RATING_LIMIT, 1_000_000L, RATING_LIMIT.max.toLong(), 1_060_000L))
    }
}
