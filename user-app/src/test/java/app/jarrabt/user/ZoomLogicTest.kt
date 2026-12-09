package app.jarrabt.user

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomLogicTest {
    @Test fun pinchStaysBetweenNormalAndMax() {
        assertEquals(1f, nextZoom(1f, 0.5f), 0f)
        assertEquals(2f, nextZoom(1f, 2f), 0f)
        assertEquals(MAX_ZOOM, nextZoom(3f, 3f), 0f)
    }

    @Test fun doubleTapTogglesBetweenNormalAndZoomed() {
        assertEquals(DOUBLE_TAP_ZOOM, doubleTapZoom(1f), 0f)
        assertEquals(1f, doubleTapZoom(DOUBLE_TAP_ZOOM), 0f)
        assertEquals(1f, doubleTapZoom(1.5f), 0f)
    }

    @Test fun noPanWhenNotZoomed() {
        assertEquals(0f, maxPan(1000f, 1f), 0f)
        assertEquals(0f, clampPan(300f, 1000f, 1f), 0f)
    }

    @Test fun panIsLimitedToTheOverhang() {
        assertEquals(500f, maxPan(1000f, 2f), 0f)
        assertEquals(500f, clampPan(900f, 1000f, 2f), 0f)
        assertEquals(-500f, clampPan(-900f, 1000f, 2f), 0f)
        assertEquals(120f, clampPan(120f, 1000f, 2f), 0f)
    }
}
