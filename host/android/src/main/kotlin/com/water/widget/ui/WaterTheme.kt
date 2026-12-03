package com.water.widget.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Typography
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.water.widget.AppThemeMode

/** Theme-aware colors for water status, feedback, and layered surfaces. */
data class WaterSemanticColors(
    val waterStrong: Color,
    val danger: Color,
    val onDanger: Color,
    val surfaceRaised: Color,
    val outlineSoft: Color,
    val scrim: Color
)

private val LightSemanticColors = WaterSemanticColors(
    waterStrong = Color(0xFF3E6F7E),
    danger = Color(0xFFA23930),
    onDanger = Color.White,
    surfaceRaised = Color(0xFFF0EFED),
    outlineSoft = Color(0xFFD8D7D4),
    scrim = Color(0x9920242A)
)

private val DarkSemanticColors = WaterSemanticColors(
    waterStrong = Color(0xFF9AB9CD),
    danger = Color(0xFFFFB4AB),
    onDanger = Color(0xFF690005),
    surfaceRaised = Color(0xFF222D3B),
    outlineSoft = Color(0xFF3B4654),
    scrim = Color(0xB3070B12)
)

private val LocalWaterSemanticColors = staticCompositionLocalOf { LightSemanticColors }

/** Shared semantic tokens. Read [colors] inside a [WaterTheme]. */
object WaterThemeTokens {
    val colors: WaterSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWaterSemanticColors.current
}

/** Consistent rounded geometry for cards, controls, sheets, and feature artwork. */
object WaterShapeTokens {
    val compact = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(17.dp)
    val prominent = RoundedCornerShape(20.dp)

    internal val material = Shapes(
        extraSmall = compact,
        small = compact,
        medium = RoundedCornerShape(12.dp),
        large = card,
        extraLarge = prominent
    )
}

private val StarDay = lightColorScheme(
    primary = Color(0xFF39424C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6EBEF),
    onPrimaryContainer = Color(0xFF2B3035),
    secondary = Color(0xFF39424C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6EBEF),
    onSecondaryContainer = Color(0xFF2B3035),
    tertiary = Color(0xFF795E39),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF1E9DB),
    onTertiaryContainer = Color(0xFF523F25),
    error = LightSemanticColors.danger,
    onError = LightSemanticColors.onDanger,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF7F6F3),
    onBackground = Color(0xFF2B3035),
    surface = Color(0xFFFFFEFD),
    surfaceContainerLowest = Color(0xFFFFFEFD),
    surfaceContainerLow = Color(0xFFFAF9F7),
    surfaceContainer = Color(0xFFF5F3F0),
    surfaceContainerHigh = LightSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFFEAE9E6),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFF2B3035),
    surfaceVariant = Color(0xFFF0EFED),
    onSurfaceVariant = Color(0xFF656B71),
    outline = Color(0xFF7A818A),
    outlineVariant = LightSemanticColors.outlineSoft,
    scrim = LightSemanticColors.scrim
)

private val StarNight = darkColorScheme(
    primary = Color(0xFFC1CAD6),
    onPrimary = Color(0xFF1C2734),
    primaryContainer = Color(0xFF304050),
    onPrimaryContainer = Color(0xFFEDF0F5),
    secondary = Color(0xFFC1CAD6),
    onSecondary = Color(0xFF1C2734),
    secondaryContainer = Color(0xFF304050),
    onSecondaryContainer = Color(0xFFEDF0F5),
    tertiary = Color(0xFFDEC092),
    onTertiary = Color(0xFF35280F),
    tertiaryContainer = Color(0xFF433624),
    onTertiaryContainer = Color(0xFFF2DEBD),
    error = DarkSemanticColors.danger,
    onError = DarkSemanticColors.onDanger,
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF10151D),
    onBackground = Color(0xFFEDF0F5),
    surface = Color(0xFF171E28),
    surfaceContainerLowest = Color(0xFF10151D),
    surfaceContainerLow = Color(0xFF171E28),
    surfaceContainer = Color(0xFF1C2633),
    surfaceContainerHigh = DarkSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFF293747),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFFEDF0F5),
    surfaceVariant = Color(0xFF222D3B),
    onSurfaceVariant = Color(0xFFA8B2BF),
    outline = Color(0xFF8391A1),
    outlineVariant = DarkSemanticColors.outlineSoft,
    scrim = DarkSemanticColors.scrim
)

internal fun starColors(dark: Boolean) = if (dark) StarNight else StarDay

@Composable
fun WaterTheme(
    mode: AppThemeMode = AppThemeMode.SYSTEM,
    door: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (mode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val assets = LocalContext.current.assets
    val archiveTypography = remember(assets) {
        val family = runCatching {
            val regular = android.graphics.fonts.Font.Builder(assets, "flutter_assets/assets/fonts/SourceHanSerifCN-Regular.otf").setWeight(400).build()
            val bold = android.graphics.fonts.Font.Builder(assets, "flutter_assets/assets/fonts/SourceHanSerifCN-Bold.otf").setWeight(700).build()
            val fonts = android.graphics.fonts.FontFamily.Builder(regular).addFont(bold).build()
            FontFamily(android.graphics.Typeface.CustomFallbackBuilder(fonts).setSystemFallback("serif").build())
        }.getOrDefault(FontFamily.Serif)
        val base = Typography()
        base.copy(
            displayLarge = base.displayLarge.copy(fontFamily = family),
            displayMedium = base.displayMedium.copy(fontFamily = family),
            displaySmall = base.displaySmall.copy(fontFamily = family),
            headlineLarge = base.headlineLarge.copy(fontFamily = family),
            headlineMedium = base.headlineMedium.copy(fontFamily = family),
            headlineSmall = base.headlineSmall.copy(fontFamily = family),
            titleLarge = base.titleLarge.copy(fontFamily = family),
            titleMedium = base.titleMedium.copy(fontFamily = family),
            titleSmall = base.titleSmall.copy(fontFamily = family),
            bodyLarge = base.bodyLarge.copy(fontFamily = family),
            bodyMedium = base.bodyMedium.copy(fontFamily = family),
            bodySmall = base.bodySmall.copy(fontFamily = family),
            labelLarge = base.labelLarge.copy(fontFamily = family),
            labelMedium = base.labelMedium.copy(fontFamily = family),
            labelSmall = base.labelSmall.copy(fontFamily = family),
        )
    }
    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors
    val palette = starColors(darkTheme)
    val colorScheme = if (door) palette.copy(
        primary = palette.tertiary, onPrimary = palette.onTertiary,
        secondaryContainer = palette.tertiaryContainer, onSecondaryContainer = palette.onTertiaryContainer
    ) else palette

    CompositionLocalProvider(
        LocalWaterSemanticColors provides semanticColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = archiveTypography,
            shapes = WaterShapeTokens.material,
            content = content
        )
    }
}
