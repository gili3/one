package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TtlCacheTest {
    private var t = 0L
    private val cache = TtlCache<String, Int>(ttlMs = 100, now = { t })

    @Test fun servesValueWithinTtl() {
        cache.put("a", 1); t = 99
        assertEquals(1, cache.get("a"))
    }

    @Test fun dropsValueAtAndAfterTtl() {
        cache.put("a", 1); t = 100
        assertNull(cache.get("a"))
    }

    @Test fun putRestartsTheClock() {
        cache.put("a", 1); t = 90; cache.put("a", 2); t = 150
        assertEquals(2, cache.get("a"))
    }

    @Test fun clearEmptiesEverything() {
        cache.put("a", 1); cache.put("b", 2); cache.clear()
        assertNull(cache.get("a")); assertNull(cache.get("b"))
    }
}
