package app.jarrabt.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Arctic Teal palette. */
object JarrabtColors {
    val DeepTeal = Color(0xFF176B70)
    val FreshTeal = Color(0xFF70B9B1)
    val PaleMint = Color(0xFFD8E9E5)
    val SoftIvory = Color(0xFFF5F7F3)
    val DarkCharcoal = Color(0xFF202F35)

    // Outlines from assets/brand/BRAND.md: chips (light mode) and cards.
    val ChipBorder = Color(0xFFC9DAD6)
    val CardBorder = Color(0xFFDDE8E5)

    // Extended tones used by cards, dark mode and accents.
    val DeepTealDark = Color(0xFF0E4A4E)
    val Sand = Color(0xFFE8B86A)
    val Coral = Color(0xFFE0675A)
    /** Error on light surfaces (T23): Coral is only 3.1:1 on Soft Ivory, this is 5.0:1 (AA for text). */
    val CoralDark = Color(0xFFC0392B)
    /** BRAND.md «نص ثانوي». 5.4:1 on Soft Ivory, 4.6:1 on Pale Mint. */
    val SecondaryText = Color(0xFF55696E)
    /** Outline of inputs on light surfaces (T23): 3.3:1 on Soft Ivory (WCAG non-text contrast). Chip/card borders keep the brand's soft ones. */
    val InputOutline = Color(0xFF6F8E8B)
    val NightSurface = Color(0xFF121C1F)
    val NightCard = Color(0xFF1B2A2E)
}

/** Rating-star colour (U-09): dark amber on light surfaces, the lighter Sand on dark ones so contrast holds in both modes. */
@Composable
fun starTint(): Color = if (isSystemInDarkTheme()) JarrabtColors.Sand else Color(0xFF9A6700)
