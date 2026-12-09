package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadProgressLogicTest {
    @Test fun percentIsClampedAndSafeWithoutTotal() {
        assertEquals(0, progressPercent(10, 0))
        assertEquals(0, progressPercent(-5, 100))
        assertEquals(50, progressPercent(50, 100))
        assertEquals(100, progressPercent(250, 100))
        assertEquals(33, progressPercent(1, 3))
    }

    @Test fun progressSumsFilesAndNeverExceedsTotal() {
        val seen = mutableListOf<Pair<Long, Long>>()
        val p = UploadProgress(300) { d, t -> seen += d to t }
        p.set("p0", 100)
        p.set("p1", 50)
        p.set("p1", 200)
        p.set("p2", 500) // a file reporting more than the total is still capped by the total
        assertEquals(listOf(100L to 300L, 150L to 300L, 300L to 300L, 300L to 300L), seen)
        assertEquals(300L, p.done())
    }

    @Test fun finishedFileKeepsItsBytesWhenAnotherStarts() {
        val p = UploadProgress(200) { _, _ -> }
        p.set("p0", 100) // finished (or reused from an earlier attempt)
        p.set("p1", 20)
        assertEquals(120L, p.done())
    }

    @Test fun throttlePublishesFirstChangesAfterIntervalAndAlwaysComplete() {
        val t = ProgressThrottle(500)
        assertTrue(t.shouldPublish(0, 1000))      // first
        assertFalse(t.shouldPublish(1, 1100))     // too soon
        assertTrue(t.shouldPublish(2, 1600))      // changed and old enough
        assertFalse(t.shouldPublish(2, 3000))     // same percentage
        assertTrue(t.shouldPublish(100, 3001))    // completion always goes out
        assertFalse(t.shouldPublish(100, 9000))   // but only once
    }
}
