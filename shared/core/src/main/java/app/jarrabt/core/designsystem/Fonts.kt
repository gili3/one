package app.jarrabt.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import app.jarrabt.core.R

/**
 * Brand font (BRAND.md): Tajawal 400 / 700 / 800, downloaded on demand from Google Fonts through Google Play services and
 * cached by the system. Nothing is bundled, so the first launch without network (or without Play services) falls back to the
 * system font until the download succeeds. The certificates in `values-v23/font_certs.xml` come from Google's own sample.
 */
private val fontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs,
)

private val tajawal = GoogleFont("Tajawal")

internal val TajawalFamily = FontFamily(
    Font(googleFont = tajawal, fontProvider = fontProvider, weight = FontWeight.Normal),
    Font(googleFont = tajawal, fontProvider = fontProvider, weight = FontWeight.Bold),
    Font(googleFont = tajawal, fontProvider = fontProvider, weight = FontWeight.ExtraBold),
)

/** Same sizes and weights, with [family] applied to every text style. */
internal fun Typography.withFontFamily(family: FontFamily): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)
