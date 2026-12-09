package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ExperienceOrderLogicTest {
    private fun e(id: String, rating: Int, at: Long, helpful: Long = 0) = Experience(
        id = id, userId = "u", userName = "س", placeId = "p", placeName = "", lat = 0.0, lng = 0.0, text = "", photos = emptyList(),
        videos = emptyList(), rating = rating, visitDateMillis = 0, status = "approved", likeCount = 0, commentCount = 0,
        createdAtMillis = at, helpfulCount = helpful,
    )
    private val list = listOf(e("a", 3, 100, 1), e("b", 5, 50, 0), e("c", 5, 200, 9), e("d", 4, 200, 9))
    private fun ids(s: ExperienceSort) = sortExperiences(list, s).map { it.id }

    @Test fun newestFirstWithIdAsTieBreak() = assertEquals(listOf("c", "d", "a", "b"), ids(ExperienceSort.NEWEST))
    @Test fun topRatedThenNewest() = assertEquals(listOf("c", "b", "d", "a"), ids(ExperienceSort.TOP_RATED))
    @Test fun helpfulThenNewest() = assertEquals(listOf("c", "d", "a", "b"), ids(ExperienceSort.HELPFUL))
    @Test fun emptyAndSingle() {
        assertEquals(emptyList<Experience>(), sortExperiences(emptyList(), ExperienceSort.HELPFUL))
        assertEquals(listOf("a"), sortExperiences(listOf(e("a", 1, 1)), ExperienceSort.TOP_RATED).map { it.id })
    }
    @Test fun inputIsNotMutated() {
        val before = list.map { it.id }
        sortExperiences(list, ExperienceSort.TOP_RATED)
        assertEquals(before, list.map { it.id })
    }
}
