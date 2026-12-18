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
    waterStrong = Color(0xFF006B80),
    danger = Color(0xFFA23930),
    onDanger = Color.White,
    surfaceRaised = Color(0xFFE7EFF8),
    outlineSoft = Color(0xFFD6E1EF),
    scrim = Color(0x9920242A)
)

private val DarkSemanticColors = WaterSemanticColors(
    waterStrong = Color(0xFF72DAEA),
    danger = Color(0xFFFFB4AB),
    onDanger = Color(0xFF690005),
    surfaceRaised = Color(0xFF1B2C43),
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
    primary = Color(0xFF214D79),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1EDFA),
    onPrimaryContainer = Color(0xFF162B44),
    secondary = Color(0xFF214D79),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1EDFA),
    onSecondaryContainer = Color(0xFF162B44),
    tertiary = Color(0xFF795E39),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF1E9DB),
    onTertiaryContainer = Color(0xFF523F25),
    error = LightSemanticColors.danger,
    onError = LightSemanticColors.onDanger,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF0F5FA),
    onBackground = Color(0xFF162B44),
    surface = Color(0xFFFFFFFF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FBFF),
    surfaceContainer = Color(0xFFEFF5FB),
    surfaceContainerHigh = LightSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFFDEE9F5),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFF162B44),
    surfaceVariant = Color(0xFFE7EFF8),
    onSurfaceVariant = Color(0xFF53667E),
    outline = Color(0xFF7A818A),
    outlineVariant = LightSemanticColors.outlineSoft,
    scrim = LightSemanticColors.scrim
)

private val StarNight = darkColorScheme(
    primary = Color(0xFFADD5FF),
    onPrimary = Color(0xFF0D2544),
    primaryContainer = Color(0xFF304050),
    onPrimaryContainer = Color(0xFFEEF4FF),
    secondary = Color(0xFFADD5FF),
    onSecondary = Color(0xFF0D2544),
    secondaryContainer = Color(0xFF304050),
    onSecondaryContainer = Color(0xFFEEF4FF),
    tertiary = Color(0xFFDEC092),
    onTertiary = Color(0xFF35280F),
    tertiaryContainer = Color(0xFF433624),
    onTertiaryContainer = Color(0xFFF2DEBD),
    error = DarkSemanticColors.danger,
    onError = DarkSemanticColors.onDanger,
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0D1625),
    onBackground = Color(0xFFEEF4FF),
    surface = Color(0xFF152337),
    surfaceContainerLowest = Color(0xFF0D1625),
    surfaceContainerLow = Color(0xFF152337),
    surfaceContainer = Color(0xFF18283D),
    surfaceContainerHigh = DarkSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFF243854),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFFEEF4FF),
    surfaceVariant = Color(0xFF1B2C43),
    onSurfaceVariant = Color(0xFFADBED4),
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
