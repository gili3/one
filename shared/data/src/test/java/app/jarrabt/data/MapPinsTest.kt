package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPinsTest {
    private fun place(id: String, name: String = "مكان", lat: Double, lng: Double) = Place(
        id = id, name = name, categoryId = "cafe", cityId = "khartoum", description = "", address = "",
        lat = lat, lng = lng, geohash = "", photos = emptyList(), phone = "",
        status = "active", featured = false, ratingAvg = 0.0, ratingCount = 0,
    )

    @Test fun unsetLocationIsDroppedFromTheMap() {
        val list = listOf(place("a", lat = 15.5, lng = 32.5), place("b", lat = 0.0, lng = 0.0), place("c", lat = 0.0, lng = 32.5))
        assertEquals(listOf("a", "c"), list.withCoordinates().map { it.id })
    }

    @Test fun navigationUriUsesFixedDecimalsRegardlessOfLocale() {
        assertEquals("google.navigation:q=15.500700,32.559900", place("a", lat = 15.5007, lng = 32.5599).navigationUri())
        // Tiny values must not turn into scientific notation (1.0E-5).
        assertEquals("google.navigation:q=0.000010,32.000000", place("a", lat = 0.00001, lng = 32.0).navigationUri())
    }

    @Test fun geoUriEncodesTheLabel() {
        val uri = place("a", name = "مقهى (الحديقة) 1", lat = 15.5, lng = 32.5).geoUri()
        assertTrue(uri.startsWith("geo:15.500000,32.500000?q=15.500000,32.500000("))
        assertTrue(uri.endsWith(")"))
        val label = uri.substringAfter("32.500000(").dropLast(1)
        assertFalse(label.contains(' '))
        assertFalse(label.contains('(') || label.contains(')'))
        assertTrue(label.contains("%20"))
    }
}
