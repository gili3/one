package app.jarrabt.user

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LikeCountTest {
    @Test fun myOwnLikeIsAddedOnTopOfTheServerCountUntilTheServerCatchesUp() {
        assertEquals(6L, shownLikeCount(serverCount = 5, delta = 1, baseCount = 5))
        assertEquals(4L, shownLikeCount(serverCount = 5, delta = -1, baseCount = 5))
    }

    @Test fun onceTheServerCountChangedMyToggleIsNotCountedTwice() {
        // I liked at 5; the Cloud Function made it 6; adding my +1 again would show 7.
        assertEquals(6L, shownLikeCount(serverCount = 6, delta = 1, baseCount = 5))
    }

    @Test fun noToggleMeansTheServerCount() {
        assertEquals(5L, shownLikeCount(5, 0, null))
    }

    @Test fun neverNegative() {
        assertEquals(0L, shownLikeCount(0, -1, 0))
    }

    @Test fun rebasedDropsOnlyAStaleDelta() {
        val stale = LikeUi(liked = true, delta = 1, baseCount = 5).rebased(serverCount = 6)
        assertEquals(0L, stale.delta)
        assertNull(stale.baseCount)
        assertEquals(true, stale.liked) // whether I liked it is not touched

        val fresh = LikeUi(liked = true, delta = 1, baseCount = 5)
        assertEquals(fresh, fresh.rebased(serverCount = 5))
    }
}
