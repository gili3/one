package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceExtrasTest {
    @Test fun websiteBlankIsEmptyAndSchemeIsAdded() {
        assertEquals("", normalizeWebsite("  "))
        assertEquals("https://example.com", normalizeWebsite("example.com"))
        assertEquals("https://example.com/a?b=1", normalizeWebsite(" example.com/a?b=1 "))
        assertEquals("http://example.com", normalizeWebsite("http://example.com"))
        assertEquals("https://example.com:8080/x", normalizeWebsite("example.com:8080/x"))
    }

    @Test fun websiteSchemeIsLowercased() {
        assertEquals("https://Example.com", normalizeWebsite("HTTPS://Example.com"))
    }

    @Test fun websiteRejectsUnsafeOrBroken() {
        assertNull(normalizeWebsite("javascript:alert(1)"))
        assertNull(normalizeWebsite("mailto:a@b.com"))
        assertNull(normalizeWebsite("ftp://example.com"))
        assertNull(normalizeWebsite("example"))
        assertNull(normalizeWebsite("exa mple.com"))
        assertNull(normalizeWebsite("https://user@example.com"))
        assertNull(normalizeWebsite("https://.com."))
        assertNull(normalizeWebsite("https://example.com/" + "a".repeat(PLACE_WEBSITE_MAX)))
    }

    @Test fun instagramAcceptsHandleOrLink() {
        assertEquals("", normalizeInstagram(""))
        assertEquals("my.place_1", normalizeInstagram("@my.place_1"))
        assertEquals("my.place_1", normalizeInstagram("https://www.instagram.com/my.place_1/?hl=ar"))
        assertNull(normalizeInstagram("my place"))
        assertNull(normalizeInstagram("a".repeat(31)))
        assertNull(normalizeInstagram("https://instagram.com/"))
    }

    @Test fun facebookAcceptsNameOrLink() {
        assertEquals("", normalizeFacebook(" "))
        assertEquals("MyPlace.sd", normalizeFacebook("https://m.facebook.com/MyPlace.sd"))
        assertEquals("MyPlace.sd", normalizeFacebook("fb.com/MyPlace.sd"))
        assertNull(normalizeFacebook("abc"))
        assertNull(normalizeFacebook("https://facebook.com/profile.php?id=123"))
    }

    @Test fun profileUrlsRoundTrip() {
        assertEquals("https://instagram.com/x.y", instagramUrl("x.y"))
        assertEquals("https://facebook.com/MyPlace", facebookUrl("MyPlace"))
    }

    @Test fun amenitiesKeepOnlyKnownKeysInOrder() {
        assertEquals(listOf("wifi", "parking"), sanitizeAmenities(listOf("parking", "bogus", "wifi", "wifi")))
        assertEquals(emptyList<String>(), sanitizeAmenities(emptyList()))
    }

    @Test fun priceLevelOutsideRangeMeansUnspecified() {
        assertEquals(0, sanitizePriceLevel(0))
        assertEquals(0, sanitizePriceLevel(-1))
        assertEquals(0, sanitizePriceLevel(PLACE_PRICE_MAX + 1))
        assertEquals(2, sanitizePriceLevel(2))
    }

    @Test fun firstInvalidExtraIsReported() {
        assertNull(placeExtrasError("", "", ""))
        assertEquals(PlaceExtrasError.WEBSITE, placeExtrasError("nope", "bad name", ""))
        assertEquals(PlaceExtrasError.INSTAGRAM, placeExtrasError("a.com", "bad name", ""))
        assertEquals(PlaceExtrasError.FACEBOOK, placeExtrasError("a.com", "ok", "abc"))
    }
}
