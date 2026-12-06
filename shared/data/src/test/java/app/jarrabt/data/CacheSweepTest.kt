package app.jarrabt.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheSweepTest {
    private val now = 10L * 24 * 60 * 60 * 1000
    private val old = now - STALE_CACHE_MS - 1
    private val fresh = now - STALE_CACHE_MS + 1

    @Test fun oldPickAndCropFilesAreStale() {
        assertTrue(isStaleCacheImage("pick_abc.jpg", old, now))
        assertTrue(isStaleCacheImage("crop_abc.jpg", old, now))
    }

    @Test fun recentFilesAreKept() {
        assertFalse(isStaleCacheImage("pick_abc.jpg", fresh, now))
        assertFalse(isStaleCacheImage("crop_abc.jpg", now, now))
    }

    @Test fun otherFilesAreNeverTouched() {
        assertFalse(isStaleCacheImage("coil_cache.jpg", old, now))
        assertFalse(isStaleCacheImage("pick_abc.mp4", old, now))
        assertFalse(isStaleCacheImage("image_manager_disk_cache", old, now))
    }
}
