package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceTagsTest {
    @Test fun parsesSeparatorsAndHashes() {
        assertEquals(listOf("عائلي", "هادئ", "wifi"), parsePlaceTags("عائلي، #هادئ, wifi"))
        assertEquals(listOf("a", "b", "c"), parsePlaceTags("#a #b\n#c"))
    }

    @Test fun dropsBlanksAndDuplicates() {
        assertEquals(listOf("a", "b"), parsePlaceTags(" a ,, # ,A, b ,"))
        assertEquals(emptyList<String>(), parsePlaceTags("  ,  # ، "))
    }

    @Test fun capsCountAndLength() {
        assertEquals(MAX_PLACE_TAGS, parsePlaceTags("1,2,3,4,5,6,7").size)
        assertEquals(MAX_PLACE_TAG_LENGTH, parsePlaceTags("x".repeat(80)).single().length)
    }

    @Test fun formatRoundTrips() {
        val tags = listOf("عائلي", "هادئ")
        assertEquals(tags, parsePlaceTags(formatPlaceTags(tags)))
    }

    @Test fun experienceTagsKeepOnlyKnownKeys() {
        assertEquals(listOf("clean", "quiet"), sanitizeExperienceTags(listOf("clean", "bogus", "clean", "quiet")))
        assertEquals(MAX_EXPERIENCE_TAGS, sanitizeExperienceTags(EXPERIENCE_TAG_KEYS).size)
    }

    @Test fun toggleAddsRemovesAndRespectsCap() {
        assertEquals(listOf("clean"), toggleExperienceTag(emptyList(), "clean"))
        assertEquals(emptyList<String>(), toggleExperienceTag(listOf("clean"), "clean"))
        val full = EXPERIENCE_TAG_KEYS.take(MAX_EXPERIENCE_TAGS)
        assertEquals(full, toggleExperienceTag(full, EXPERIENCE_TAG_KEYS.last()))
        assertEquals(full, toggleExperienceTag(full, "bogus"))
    }
}
