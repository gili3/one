package app.jarrabt.core.designsystem

import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Test

class JarrabtColorsTest {
    @Test
    fun primaryIsDeepTeal() {
        assertEquals(0xFF176B70.toInt(), JarrabtColors.DeepTeal.toArgb())
    }

    @Test
    fun backgroundIsSoftIvory() {
        assertEquals(0xFFF5F7F3.toInt(), JarrabtColors.SoftIvory.toArgb())
    }
}
