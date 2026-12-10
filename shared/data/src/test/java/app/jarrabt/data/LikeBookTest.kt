package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LikeBookTest {
    private val now = 1_000_000L

    @Test fun aTapLikesAtOnceAndMovesTheCountByOne() {
        val begin = likeBegin(emptyMap(), "e1", serverCount = 5, nowMillis = now)!!
        assertTrue(begin.target)
        val e = begin.book.getValue("e1")
        assertTrue(e.liked)
        assertTrue(e.pending)
        assertEquals(6L, likeShownCount(e, serverCount = 5, nowMillis = now))
    }

    @Test fun aSecondTapWhileTheFirstIsRunningIsIgnored() {
        val first = likeBegin(emptyMap(), "e1", 5, now)!!
        assertNull(likeBegin(first.book, "e1", 5, now + 1))
    }

    @Test fun failureGoesBackToTheStateBeforeTheTap() {
        val begin = likeBegin(emptyMap(), "e1", 5, now)!!
        val back = likeRolledBack(begin.book, "e1", now + 10)
        val e = back.getValue("e1")
        assertFalse(e.liked)
        assertFalse(e.pending)
        assertEquals(5L, likeShownCount(e, serverCount = 5, nowMillis = now + 10)) // no own count kept: the screen's count applies
    }

    @Test fun unlikeTakesOneOffAndFailureOfItPutsItBack() {
        var book = likeLoaded(emptyMap(), "e1", liked = true)
        val begin = likeBegin(book, "e1", serverCount = 8, nowMillis = now)!!
        assertFalse(begin.target)
        assertEquals(7L, likeShownCount(begin.book.getValue("e1"), 8, now))
        book = likeRolledBack(begin.book, "e1", now + 5)
        assertTrue(book.getValue("e1").liked)
    }

    @Test fun theCountNeverGoesBelowZero() {
        val book = likeLoaded(emptyMap(), "e1", liked = true)
        val begin = likeBegin(book, "e1", serverCount = 0, nowMillis = now)!!
        assertEquals(0L, likeShownCount(begin.book.getValue("e1"), 0, now))
    }

    @Test fun anotherScreenWithAStaleServerCountShowsMyCountWhileItIsFresh() {
        val begin = likeBegin(emptyMap(), "e1", serverCount = 5, nowMillis = now)!!
        val done = likeCommitted(begin.book, "e1", now + 100)
        // The place page still holds a card loaded with 5; the detail screen made it 6.
        assertEquals(6L, likeShownCount(done["e1"], serverCount = 5, nowMillis = now + 60_000))
        // After the trust window the server's number wins again.
        assertEquals(9L, likeShownCount(done["e1"], serverCount = 9, nowMillis = now + 100 + LIKE_COUNT_TRUST_MS))
    }

    @Test fun nothingKnownShowsTheServerCount() {
        assertEquals(4L, likeShownCount(null, 4, now))
        assertFalse(likeIsLiked(null))
    }

    @Test fun theLoadedFlagNeverOverridesATapInFlight() {
        val begin = likeBegin(emptyMap(), "e1", 5, now)!!
        val after = likeLoaded(begin.book, "e1", liked = false) // a slow first load answers after the tap
        assertTrue(after.getValue("e1").liked)
    }

    @Test fun theLoadedFlagKeepsAKnownCount() {
        val done = likeCommitted(likeBegin(emptyMap(), "e1", 5, now)!!.book, "e1", now)
        val after = likeLoaded(done, "e1", liked = true)
        assertEquals(6L, likeShownCount(after["e1"], 5, now + 1))
    }
}
