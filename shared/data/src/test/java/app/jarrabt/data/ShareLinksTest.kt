package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinksTest {
    private val host = "my-project.web.app"

    @Test fun buildsPlaceAndEventLinks() {
        assertEquals("https://my-project.web.app/place/abc_1-Z", shareLink(host, ShareKind.PLACE, "abc_1-Z"))
        assertEquals("https://my-project.web.app/event/e9", shareLink(host, ShareKind.EVENT, "e9"))
    }

    @Test fun noLinkWhenHostIsMissingOrInvalid() {
        for (bad in listOf("", "localhost", "https://x.app", "x.app/path", "X.APP", "x .app")) assertNull(bad, shareLink(bad, ShareKind.PLACE, "a"))
    }

    @Test fun noLinkForUnsafeIds() {
        for (bad in listOf("", "a/b", "a?x=1", "a b", "..", "x".repeat(129))) assertNull(bad, shareLink(host, ShareKind.PLACE, bad))
    }

    @Test fun hostValidation() {
        assertTrue(isValidLinkHost("a.b"))
        assertFalse(isValidLinkHost("a"))
    }

    @Test fun appLinkAndFindRoundTrip() {
        assertEquals("jarrabt://place/p_1", appLink(ShareKind.PLACE, "p_1"))
        assertNull(appLink(ShareKind.PLACE, "a/b"))
        val msg = "مقهى النيل\nhttps://www.google.com/maps/search/?api=1&query=15.5,32.5\nافتحه في جرّبت:\njarrabt://event/ev-9\nشكراً"
        assertEquals(ShareTarget(ShareKind.EVENT, "ev-9"), findShareTarget(msg))
        assertEquals(ShareTarget(ShareKind.PLACE, "p1"), findShareTarget("jarrabt://place/p1"))
    }

    @Test fun findIgnoresEverythingElse() {
        assertNull(findShareTarget(""))
        assertNull(findShareTarget("جرّبت place/p1"))
        assertNull(findShareTarget("jarrabt://admin/p1"))
        assertNull(findShareTarget("jarrabt://place/"))
        assertNull(findShareTarget("https://my-project.web.app/place/p1")) // website links only count when the host is configured
    }

    @Test fun findAcceptsTheConfiguredWebsiteLinkToo() {
        assertEquals(ShareTarget(ShareKind.PLACE, "p1"), findShareTarget("see https://my-project.web.app/place/p1 ok", host))
        assertNull(findShareTarget("https://evil.example/place/p1", host))
        assertEquals(ShareTarget(ShareKind.EVENT, "e1"), findShareTarget("https://my-project.web.app/place/ jarrabt://event/e1", host))
    }

    @Test fun mapsLinkNeedsARealPoint() {
        assertEquals("https://www.google.com/maps/search/?api=1&query=15.500000,32.560000", mapsLink(15.5, 32.56))
        assertNull(mapsLink(0.0, 0.0))
        assertNull(mapsLink(91.0, 10.0))
        assertNull(mapsLink(Double.NaN, 10.0))
    }

    @Test fun bodyKeepsNonBlankLinesInOrder() {
        assertEquals("a\nb\nc", shareBody("a", null, " ", "b", "c"))
    }

    @Test fun anExperienceHasItsOwnDeepLink() {
        assertEquals("jarrabt://experience/p1_u3", appLink(ShareKind.EXPERIENCE, "p1_u3"))
        assertEquals("https://my-project.web.app/experience/p1_u3", shareLink("my-project.web.app", ShareKind.EXPERIENCE, "p1_u3"))
        assertEquals(ShareTarget(ShareKind.EXPERIENCE, "p1_u3"), findShareTarget("look jarrabt://experience/p1_u3 ok"))
        assertEquals(ShareTarget(ShareKind.EXPERIENCE, "p1_u3"), findShareTarget("https://my-project.web.app/experience/p1_u3", "my-project.web.app"))
        assertNull(findShareTarget("jarrabt://experience/"))
    }
}
