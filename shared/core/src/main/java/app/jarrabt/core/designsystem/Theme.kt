package app.jarrabt.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = JarrabtColors.DeepTeal,
    onPrimary = JarrabtColors.SoftIvory,
    primaryContainer = JarrabtColors.PaleMint,
    onPrimaryContainer = JarrabtColors.DeepTealDark,
    secondary = JarrabtColors.FreshTeal,
    onSecondary = JarrabtColors.DarkCharcoal,
    secondaryContainer = JarrabtColors.PaleMint,
    onSecondaryContainer = JarrabtColors.DarkCharcoal,
    tertiary = JarrabtColors.Sand,
    onTertiary = JarrabtColors.DarkCharcoal,
    error = JarrabtColors.CoralDark,
    onError = Color.White,
    background = JarrabtColors.SoftIvory,
    onBackground = JarrabtColors.DarkCharcoal,
    surface = JarrabtColors.SoftIvory,
    onSurface = JarrabtColors.DarkCharcoal,
    surfaceVariant = JarrabtColors.PaleMint,
    onSurfaceVariant = JarrabtColors.SecondaryText,
    outline = JarrabtColors.InputOutline,
    outlineVariant = JarrabtColors.PaleMint,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = JarrabtColors.FreshTeal,
    onPrimary = JarrabtColors.DarkCharcoal,
    primaryContainer = JarrabtColors.DeepTealDark,
    onPrimaryContainer = JarrabtColors.PaleMint,
    secondary = JarrabtColors.PaleMint,
    onSecondary = JarrabtColors.DarkCharcoal,
    tertiary = JarrabtColors.Sand,
    onTertiary = JarrabtColors.DarkCharcoal,
    error = JarrabtColors.Coral,
    background = JarrabtColors.NightSurface,
    onBackground = JarrabtColors.SoftIvory,
    surface = JarrabtColors.NightSurface,
    onSurface = JarrabtColors.SoftIvory,
    surfaceVariant = JarrabtColors.NightCard,
    onSurfaceVariant = JarrabtColors.PaleMint,
)

private val JarrabtShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(20.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val JarrabtTypography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
).withFontFamily(TajawalFamily)

/** Arabic-first: layout is forced RTL regardless of device locale. Follows system dark mode. */
@Composable
fun JarrabtTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            shapes = JarrabtShapes,
            typography = JarrabtTypography,
            content = content,
        )
    }
}
