package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceFeedLogicTest {
    private fun exp(id: String, t: Long, photos: List<String> = listOf("p"), videos: List<String> = emptyList()) = Experience(
        id = id, userId = id.substringAfter('_'), userName = "س", placeId = id.substringBefore('_'), placeName = "", lat = 0.0, lng = 0.0, text = "",
        photos = photos, videos = videos, rating = 5, visitDateMillis = 0, status = "approved", likeCount = 0, commentCount = 0, createdAtMillis = t,
    )
    private fun rating(id: String, t: Long) = RatingEntry(id, id.substringAfter('_'), id.substringBefore('_'), 4, t)
    private val key: (Any) -> FeedKey = { x -> if (x is Experience) FeedKey(x.createdAtMillis, x.id) else (x as RatingEntry).let { FeedKey(it.createdAtMillis, it.id) } }
    private fun ids(l: List<Any>) = l.map { if (it is Experience) "e:" + it.id else "r:" + (it as RatingEntry).id }

    @Test fun nothingShowsUntilEverySourceThatMayHaveMoreWasRead() {
        val st = FeedMergeState<Any>(bufferA = listOf(exp("p_a", 10)), lastA = FeedKey(10, "p_a"))
        val (out, rest) = drainMerged(st, key)
        assertTrue(out.isEmpty())
        assertEquals(st, rest)
    }

    @Test fun mergesNewestFirstAndHoldsBackWhatMayBePrecededByUnreadItems() {
        // A read down to t=50, B read down to t=80: B may still hold items between 80 and below, so only items >= 80 are safe.
        val st = FeedMergeState<Any>(
            bufferA = listOf(exp("p_a1", 100), exp("p_a2", 50)), bufferB = listOf(rating("p_b1", 90), rating("p_b2", 80)),
            lastA = FeedKey(50, "p_a2"), lastB = FeedKey(80, "p_b2"),
        )
        val (out, rest) = drainMerged(st, key)
        // A's last key (50) is older than B's (80): the newest boundary is 80. Items >= 80 are safe.
        assertEquals(listOf("e:p_a1", "r:p_b1", "r:p_b2"), ids(out))
        assertEquals(listOf("p_a2"), rest.bufferA.map { (it as Experience).id })
        assertTrue(rest.bufferB.isEmpty())
    }

    @Test fun aFinishedSourceNeverBlocks() {
        val st = FeedMergeState<Any>(
            bufferA = listOf(exp("p_a1", 100)), bufferB = listOf(rating("p_b1", 90), rating("p_b2", 10)),
            endB = true, lastA = FeedKey(100, "p_a1"), lastB = FeedKey(10, "p_b2"),
        )
        val (out, _) = drainMerged(st, key)
        assertEquals(listOf("e:p_a1"), ids(out)) // A may hold more (older than 100) but B's 90 is older than 100 and A is the blocker: only >= 100
    }

    @Test fun bothFinishedReleasesEverythingInOrder() {
        val st = FeedMergeState<Any>(
            bufferA = listOf(exp("p_a1", 100), exp("p_a2", 5)), bufferB = listOf(rating("p_b1", 90)),
            endA = true, endB = true, lastA = FeedKey(5, "p_a2"), lastB = FeedKey(90, "p_b1"),
        )
        val (out, rest) = drainMerged(st, key)
        assertEquals(listOf("e:p_a1", "r:p_b1", "e:p_a2"), ids(out))
        assertTrue(rest.finished)
    }

    @Test fun sameTimeIsOrderedByIdDescendingSoNothingIsLostOrRepeated() {
        val st = FeedMergeState<Any>(
            bufferA = listOf(exp("p_a", 7)), bufferB = listOf(rating("p_b", 7)), endA = true, endB = true, lastA = FeedKey(7, "p_a"), lastB = FeedKey(7, "p_b"),
        )
        assertEquals(listOf("r:p_b", "e:p_a"), ids(drainMerged(st, key).first))
    }

    @Test fun cardsCoverTheRatingLineOfTheSameUserInTheAllFilter() {
        val e = exp("p_u1", 10)
        val list = listOf(
            PlaceFeedItem.RatingItem(rating("p_u1", 12), "علي", null), PlaceFeedItem.ExperienceItem(e, 4), PlaceFeedItem.RatingItem(rating("p_u2", 5), "منى", null),
        )
        assertEquals(listOf("experience:p_u1", "rating:p_u2"), list.withoutLinesCoveredByCards().map { it.key })
    }

    @Test fun keysDifferBetweenAnExperienceAndARatingOfTheSameDocumentId() {
        assertTrue(PlaceFeedItem.ExperienceItem(exp("p_u1", 1), null).key != PlaceFeedItem.RatingItem(rating("p_u1", 1), "", null).key)
    }

    @Test fun mediaMeansAPhotoOrAVideo() {
        assertTrue(exp("p_a", 1, photos = listOf("x")).hasMedia())
        assertTrue(exp("p_a", 1, photos = emptyList(), videos = listOf("v")).hasMedia())
        assertTrue(!exp("p_a", 1, photos = listOf(" "), videos = emptyList()).hasMedia())
    }
}
