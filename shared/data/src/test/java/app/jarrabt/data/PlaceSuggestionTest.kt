package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceSuggestionTest {
    private val ready = PlaceSuggestionDraft(name = "مقهى النيل", categoryId = "cafe", cityId = "khartoum", lat = 15.5, lng = 32.5)

    @Test fun readyDraftHasNoIssue() = assertNull(ready.firstIssue())

    @Test fun shortOrBlankNameBlocks() {
        assertEquals(SuggestionIssue.NAME, ready.copy(name = " ").firstIssue())
        assertEquals(SuggestionIssue.NAME, ready.copy(name = "م").firstIssue())
        assertEquals(SuggestionIssue.NAME, ready.copy(name = "م".repeat(MAX_SUGGESTION_NAME + 1)).firstIssue())
    }

    @Test fun categoryAndCityAreRequired() {
        assertEquals(SuggestionIssue.CATEGORY, ready.copy(categoryId = "").firstIssue())
        assertEquals(SuggestionIssue.CITY, ready.copy(cityId = "").firstIssue())
    }

    @Test fun locationMustBeChosenAndInRange() {
        assertEquals(SuggestionIssue.LOCATION, ready.copy(lat = null).firstIssue())
        assertEquals(SuggestionIssue.LOCATION, ready.copy(lng = null).firstIssue())
        assertEquals(SuggestionIssue.LOCATION, ready.copy(lat = 0.0, lng = 0.0).firstIssue()) // (0,0) means "unset"
        assertEquals(SuggestionIssue.LOCATION, ready.copy(lat = 91.0).firstIssue())
        assertEquals(SuggestionIssue.LOCATION, ready.copy(lng = -181.0).firstIssue())
    }

    @Test fun issuesAreReportedTopToBottom() {
        assertEquals(SuggestionIssue.NAME, PlaceSuggestionDraft().firstIssue())
        assertEquals(SuggestionIssue.CATEGORY, PlaceSuggestionDraft(name = "مقهى").firstIssue())
    }
}
