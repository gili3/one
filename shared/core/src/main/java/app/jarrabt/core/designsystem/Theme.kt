package app.jarrabt.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

private val LightColors = lightColorScheme(
    primary = JarrabtColors.DeepTeal,
    onPrimary = JarrabtColors.SoftIvory,
    secondary = JarrabtColors.FreshTeal,
    onSecondary = JarrabtColors.DarkCharcoal,
    secondaryContainer = JarrabtColors.PaleMint,
    onSecondaryContainer = JarrabtColors.DarkCharcoal,
    background = JarrabtColors.SoftIvory,
    onBackground = JarrabtColors.DarkCharcoal,
    surface = JarrabtColors.SoftIvory,
    onSurface = JarrabtColors.DarkCharcoal,
    surfaceVariant = JarrabtColors.PaleMint,
    onSurfaceVariant = JarrabtColors.DarkCharcoal,
)

/** Arabic-first: layout is forced RTL regardless of device locale. */
@Composable
fun JarrabtTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = LightColors, content = content)
    }
}
