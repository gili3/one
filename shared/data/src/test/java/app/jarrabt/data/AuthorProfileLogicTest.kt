package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorProfileLogicTest {
    @Test fun onlyAModeratorKeptPictureIsPublic() {
        assertEquals("https://x/a.jpg", reviewedAvatarUrl("https://x/a.jpg", "https://x/a.jpg"))
        assertNull(reviewedAvatarUrl("https://x/new.jpg", "https://x/old.jpg")) // changed after review
        assertNull(reviewedAvatarUrl("https://x/a.jpg", ""))                     // never reviewed
        assertNull(reviewedAvatarUrl("", ""))                                     // no picture
    }

    @Test fun displayNameAndInitial() {
        assertEquals("سارة", authorDisplayName("  سارة "))
        assertNull(authorDisplayName("   "))
        assertEquals("س", authorInitial(" سارة"))
        assertEquals("", authorInitial(""))
    }
}
