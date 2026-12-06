package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLogicTest {
    private val mb = 1024L * 1024

    @Test fun largeResolutionIsCompressedWhateverTheSize() {
        assertTrue(videoNeedsCompression(1920, 1080, 3 * mb))
        assertTrue(videoNeedsCompression(1080, 1920, 3 * mb)) // portrait: the short side counts
    }
    @Test fun smallResolutionIsCompressedOnlyWhenTheFileIsBig() {
        assertFalse(videoNeedsCompression(1280, 720, 5 * mb))
        assertTrue(videoNeedsCompression(1280, 720, 20 * mb))
        assertTrue(videoNeedsCompression(640, 360, 9 * mb))
    }
    @Test fun unknownDimensionsAreCompressed() = assertTrue(videoNeedsCompression(0, 0, 1 * mb))

    @Test fun scaleTargetNeverScalesUp() {
        assertEquals(720, videoScaleTarget(1920, 1080))
        assertEquals(720, videoScaleTarget(1080, 1920))
        assertNull(videoScaleTarget(1280, 720))
        assertNull(videoScaleTarget(640, 480))
        assertNull(videoScaleTarget(0, 0))
    }
    @Test fun compressedFileIsKeptOnlyWhenSmaller() {
        assertTrue(keepCompressedVideo(40 * mb, 10 * mb))
        assertFalse(keepCompressedVideo(10 * mb, 10 * mb))
        assertFalse(keepCompressedVideo(10 * mb, 12 * mb))
        assertFalse(keepCompressedVideo(10 * mb, 0))
    }

    @Test fun aNewVideoBringsItsOwnPoster() {
        assertEquals(listOf("t-new"), videoThumbsFor(emptyList(), emptyList(), listOf("v-new"), listOf("t-new")))
        assertEquals(listOf("t-new"), videoThumbsFor(emptyList(), listOf("t-old"), listOf("v-new"), listOf("t-new")))
    }

    @Test fun aNewVideoWithoutAReadableFrameHasNoPosterAndDoesNotKeepTheOldOne() {
        assertEquals(emptyList<String>(), videoThumbsFor(emptyList(), listOf("t-old"), listOf("v-new"), emptyList()))
    }

    @Test fun aKeptVideoKeepsItsPosterAndNoVideoMeansNoPoster() {
        assertEquals(listOf("t-old"), videoThumbsFor(listOf("v-old"), listOf("t-old"), emptyList(), emptyList()))
        assertEquals(emptyList<String>(), videoThumbsFor(listOf("v-old"), emptyList(), emptyList(), emptyList()))
        assertEquals(emptyList<String>(), videoThumbsFor(emptyList(), listOf("t-old"), emptyList(), emptyList()))
    }

    @Test fun staleThumbsAreTheOnesNoLongerReferenced() {
        assertEquals(listOf("a"), staleVideoThumbs(listOf("a"), emptyList()))
        assertEquals(listOf("a"), staleVideoThumbs(listOf("a"), listOf("b")))
        assertEquals(emptyList<String>(), staleVideoThumbs(listOf("a"), listOf("a")))
        assertEquals(emptyList<String>(), staleVideoThumbs(emptyList(), listOf("a")))
    }

    @Test fun posterIsScaledDownToTheLongestSideAndNeverUp() {
        assertEquals(480 to 270, posterSize(1920, 1080))
        assertEquals(270 to 480, posterSize(1080, 1920))
        assertEquals(480 to 480, posterSize(2000, 2000))
        assertEquals(320 to 240, posterSize(320, 240))
        assertEquals(480 to 480, posterSize(480, 480))
    }

    @Test fun posterSizeKeepsAtLeastOnePixelAndRejectsUnusableFrames() {
        assertEquals(480 to 1, posterSize(100_000, 10))
        assertNull(posterSize(0, 100))
        assertNull(posterSize(100, -1))
        assertNull(posterSize(100, 100, 0))
    }
}
