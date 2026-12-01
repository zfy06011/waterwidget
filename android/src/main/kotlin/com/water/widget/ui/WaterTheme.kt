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
    waterStrong = Color(0xFF286B65),
    danger = Color(0xFFA23930),
    onDanger = Color.White,
    surfaceRaised = Color(0xFFEEF2EF),
    outlineSoft = Color(0xFFD5DDD8),
    scrim = Color(0x990A1D22)
)

private val DarkSemanticColors = WaterSemanticColors(
    waterStrong = Color(0xFF84CDCC),
    danger = Color(0xFFFFB4AB),
    onDanger = Color(0xFF690005),
    surfaceRaised = Color(0xFF21353B),
    outlineSoft = Color(0xFF38525A),
    scrim = Color(0xB300090C)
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

private val LightColors = lightColorScheme(
    primary = Color(0xFF181818),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6E5DF),
    onPrimaryContainer = Color(0xFF181818),
    secondary = Color(0xFF53594F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEAEAE4),
    onSecondaryContainer = Color(0xFF242722),
    tertiary = Color(0xFF635A49),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEEE9DE),
    onTertiaryContainer = Color(0xFF2A261E),
    error = LightSemanticColors.danger,
    onError = LightSemanticColors.onDanger,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4F3EF),
    onBackground = Color(0xFF181818),
    surface = Color(0xFFFDFCFA),
    surfaceContainerLowest = Color(0xFFFDFCFA),
    surfaceContainerLow = Color(0xFFF8F7F3),
    surfaceContainer = Color(0xFFF4F3EF),
    surfaceContainerHigh = LightSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFFECEBE5),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFF181818),
    surfaceVariant = Color(0xFFECECE6),
    onSurfaceVariant = Color(0xFF646B62),
    outline = Color(0xFF84877F),
    outlineVariant = LightSemanticColors.outlineSoft,
    scrim = LightSemanticColors.scrim
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF2F2F2),
    onPrimary = Color(0xFF181818),
    primaryContainer = Color(0xFF3A3A3A),
    onPrimaryContainer = Color(0xFFE6E5DF),
    secondary = Color(0xFFD0D1C8),
    onSecondary = Color(0xFF343434),
    secondaryContainer = Color(0xFF3A3A38),
    onSecondaryContainer = Color(0xFFEAEAE4),
    tertiary = Color(0xFFCDC5B7),
    onTertiary = Color(0xFF482900),
    tertiaryContainer = Color(0xFF423D34),
    onTertiaryContainer = Color(0xFFEEE9DE),
    error = DarkSemanticColors.danger,
    onError = DarkSemanticColors.onDanger,
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF191919),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF242424),
    surfaceContainerLowest = Color(0xFF191919),
    surfaceContainerLow = Color(0xFF242424),
    surfaceContainer = Color(0xFF2D2D2D),
    surfaceContainerHigh = DarkSemanticColors.surfaceRaised,
    surfaceContainerHighest = Color(0xFF3A3A3A),
    surfaceTint = Color.Transparent,
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF2D2D2D),
    onSurfaceVariant = Color(0xFFB7B7B7),
    outline = Color(0xFF82827C),
    outlineVariant = DarkSemanticColors.outlineSoft,
    scrim = DarkSemanticColors.scrim
)

private val StarDay = LightColors.copy(
    surfaceContainerLowest = Color(0xFFFFFEFD), surfaceContainerLow = Color(0xFFF8F9F6),
    surfaceContainer = Color(0xFFF2F5F1), surfaceContainerHighest = Color(0xFFE7EFEB),
    tertiary = Color(0xFF795E39), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF1E9DB), onTertiaryContainer = Color(0xFF523F25),
    background = Color(0xFFF7F6F3), surface = Color(0xFFFFFEFD),
    onBackground = Color(0xFF2B3035), onSurface = Color(0xFF2B3035),
    onSurfaceVariant = Color(0xFF565E63), surfaceVariant = Color(0xFFEEF2EF),
    primary = Color(0xFF286B65), onPrimary = Color.White,
    secondaryContainer = Color(0xFFDDEDE8), onSecondaryContainer = Color(0xFF22443F),
    outline = Color(0xFF6C827E), outlineVariant = Color(0xFFD5DDD8)
)

private val StarNight = DarkColors.copy(
    surfaceContainerLowest = Color(0xFF0A1015), surfaceContainerLow = Color(0xFF111C23),
    surfaceContainer = Color(0xFF182831), surfaceContainerHighest = Color(0xFF2B434A),
    tertiary = Color(0xFFDEC092), onTertiary = Color(0xFF35280F),
    tertiaryContainer = Color(0xFF433624), onTertiaryContainer = Color(0xFFF2DEBD),
    background = Color(0xFF0A1015), surface = Color(0xFF111C23),
    onBackground = Color(0xFFEDF1ED), onSurface = Color(0xFFEDF1ED),
    onSurfaceVariant = Color(0xFF9BAEB5), surfaceVariant = Color(0xFF1D2E35),
    primary = Color(0xFF84CDCC), onPrimary = Color(0xFF102C2D),
    secondaryContainer = Color(0xFF244147), onSecondaryContainer = Color(0xFFDAF0EC),
    outline = Color(0xFF829C9E), outlineVariant = Color(0xFF38525A)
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
