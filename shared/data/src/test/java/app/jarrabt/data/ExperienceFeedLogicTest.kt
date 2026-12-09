package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceFeedLogicTest {
    private fun exp(id: String, photos: List<String>) = Experience(
        id = id, userId = "u", userName = "س", placeId = "p", placeName = "", lat = 0.0, lng = 0.0, text = "", photos = photos, videos = emptyList(),
        rating = 5, visitDateMillis = 0, status = "approved", likeCount = 0, commentCount = 0, createdAtMillis = 0,
    )

    @Test fun anExperienceWithAPhotoShows() {
        assertTrue(exp("1", listOf("a")).hasPhoto())
    }

    @Test fun noPhotosOrOnlyBlankOnesDoNotShow() {
        assertFalse(exp("1", emptyList()).hasPhoto())
        assertFalse(exp("2", listOf("", "  ")).hasPhoto())
    }

    @Test fun feedKeepsOrderAndDropsPhotolessOnes() {
        val out = listOf(exp("1", listOf("a")), exp("2", emptyList()), exp("3", listOf("", "c")), exp("4", emptyList())).forPhotoFeed()
        assertEquals(listOf("1", "3"), out.map { it.id })
    }

    @Test fun emptyFeedStaysEmpty() {
        assertTrue(emptyList<Experience>().forPhotoFeed().isEmpty())
    }
}
