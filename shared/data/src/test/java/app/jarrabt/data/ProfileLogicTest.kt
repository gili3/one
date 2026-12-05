package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLogicTest {
    private fun exp(id: String, photos: List<String>, status: String = "approved", placeId: String = "p$id") = Experience(
        id = id, userId = "u", userName = "س", placeId = placeId, placeName = "", lat = 0.0, lng = 0.0, text = "", photos = photos, videos = emptyList(),
        rating = 5, visitDateMillis = 0, status = status, likeCount = 0, commentCount = 0, createdAtMillis = 0,
    )

    @Test fun photosTakeFirstPhotoOfEachExperienceInOrder() {
        val out = profilePhotos(listOf(exp("1", listOf("a", "b")), exp("2", listOf("c"))))
        assertEquals(listOf("a", "c"), out.map { it.url })
        assertEquals(listOf("p1", "p2"), out.map { it.placeId })
    }

    @Test fun experiencesWithoutPhotosAndRejectedOnesAreSkipped() {
        val out = profilePhotos(listOf(exp("1", emptyList()), exp("2", listOf("x"), status = "rejected"), exp("3", listOf("", "y")), exp("4", listOf("z"), status = "pending")))
        assertEquals(listOf("y", "z"), out.map { it.url }) // blank url skipped; pending (own, awaiting review) is kept
    }

    @Test fun gridIsCapped() {
        val many = (1..20).map { exp("$it", listOf("u$it")) }
        assertEquals(PROFILE_GRID_MAX, profilePhotos(many).size)
        assertEquals(2, profilePhotos(many, max = 2).size)
        assertTrue(profilePhotos(emptyList()).isEmpty())
    }

    @Test fun avatarInitialIsFirstVisibleCharacter() {
        assertEquals("س", avatarInitial("  سارة"))
        assertEquals("A", avatarInitial("Amal"))
        assertEquals("؟", avatarInitial("   "))
    }
}
