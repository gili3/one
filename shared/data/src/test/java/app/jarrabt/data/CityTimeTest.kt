package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class CityTimeTest {
    private val device = TimeZone.getTimeZone("Asia/Tokyo") // stands in for "the phone's zone", never equal to a city zone below
    private val khartoum = Taxon("khartoum", "الخرطوم", active = true, order = 0, timeZone = "Africa/Khartoum")
    private val cairo = Taxon("cairo", "القاهرة", active = true, order = 1, timeZone = "Africa/Cairo")
    private val unset = Taxon("jeddah", "جدة", active = true, order = 2)
    private val broken = Taxon("x", "س", active = true, order = 3, timeZone = "Not/AZone")
    private val cities = listOf(khartoum, cairo, unset, broken)

    @Test fun knownIdsAreAcceptedAndOthersRejected() {
        assertTrue(isKnownTimeZone("Africa/Khartoum"))
        assertTrue(isKnownTimeZone("UTC"))
        for (bad in listOf("", "  ", "Not/AZone", "khartoum", "GMT+99:99x")) assertFalse(bad, isKnownTimeZone(bad))
    }

    @Test fun parseTrimsAndRejectsUnknown() {
        assertEquals("Africa/Khartoum", parseTimeZoneId("  Africa/Khartoum "))
        assertNull(parseTimeZoneId(""))
        assertNull(parseTimeZoneId("Mars/Olympus"))
    }

    @Test fun aCityWithAZoneUsesItWhateverTheDeviceZoneIs() {
        assertEquals("Africa/Khartoum", zoneForCity(cities, "khartoum", device).id)
        assertEquals("Africa/Cairo", zoneForCity(cities, "cairo", device).id)
    }

    @Test fun missingBlankUnknownOrAbsentCityFallsBackToTheDeviceZone() {
        assertEquals(device, zoneForCity(cities, "jeddah", device)) // no zone set: behaves as before T30
        assertEquals(device, zoneForCity(cities, "x", device)) // unknown id is never turned into GMT
        assertEquals(device, zoneForCity(cities, "nowhere", device))
        assertEquals(device, zoneForCity(cities, null, device))
        assertEquals(device, zoneForCity(emptyList(), "khartoum", device))
    }

    @Test fun openNowFollowsTheCityClockNotThePhoneClock() {
        // 09:00–17:00 every day, judged at 2026-12-03 14:00 UTC: 16:00 in Khartoum (UTC+2) = open, but 23:00 on a phone in Tokyo = closed.
        val hours = parseOpeningHours("يومياً 9ص–5م")!!
        val now = 1_796_306_400_000L // 2026-12-03T14:00:00Z
        assertTrue(hours.statusAt(now, zoneForCity(cities, "khartoum", device)) is OpenStatus.Open)
        assertEquals(OpenStatus.Closed, hours.statusAt(now, device))
    }
}
