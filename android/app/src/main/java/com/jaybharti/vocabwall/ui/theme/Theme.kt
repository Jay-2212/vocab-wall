package com.jaybharti.vocabwall.ui.theme

import android.content.res.AssetManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/* ------------------------------------------------------------------------------------------------
 * Colours: one fixed, monochrome dark scheme (design.md). No light scheme, no dynamic colour.
 * --------------------------------------------------------------------------------------------- */

object VocabColors {
    val Black = Color(0xFF000000)
    val White = Color(0xFFFFFFFF)

    val SurfaceContainerLowest = Color(0xFF050505)
    val SurfaceContainerLow = Color(0xFF0C0C0C)
    val SurfaceContainer = Color(0xFF121212)
    val SurfaceContainerHigh = Color(0xFF1A1A1A)
    val SurfaceContainerHighest = Color(0xFF222222)

    val OnSurface = Color(0xFFEDEDED)
    val OnSurfaceVariant = Color(0xFFA0A0A0)
    val Outline = Color(0xFF3A3A3A)
    val OutlineVariant = Color(0xFF262626)

    val PrimaryContainer = Color(0xFF2A2A2A)
    val Secondary = Color(0xFFCFCFCF)
    val Tertiary = Color(0xFFBDBDBD)
    val Error = Color(0xFFFF8A80)

    /** Text greys used to echo the wallpaper (never dimmer than #808080 for text). */
    val Definition = Color(0xFFCFCFCF)
    val Example = Color(0xFF9A9A9A)
    val Label = Color(0xFF8A8A8A)

    /** Decorative only (not text): the empty-state "Aa" glyph. */
    val Ghost = Color(0xFF2A2A2A)
}

private val VocabDarkScheme: ColorScheme = darkColorScheme(
    primary = VocabColors.White,
    onPrimary = VocabColors.Black,
    primaryContainer = VocabColors.PrimaryContainer,
    onPrimaryContainer = VocabColors.White,
    inversePrimary = VocabColors.Outline,
    secondary = VocabColors.Secondary,
    onSecondary = VocabColors.Black,
    secondaryContainer = VocabColors.OutlineVariant,
    onSecondaryContainer = VocabColors.White,
    tertiary = VocabColors.Tertiary,
    onTertiary = VocabColors.Black,
    tertiaryContainer = VocabColors.SurfaceContainerHighest,
    onTertiaryContainer = VocabColors.White,
    background = VocabColors.Black,
    onBackground = VocabColors.OnSurface,
    surface = VocabColors.Black,
    onSurface = VocabColors.OnSurface,
    surfaceVariant = VocabColors.SurfaceContainerHigh,
    onSurfaceVariant = VocabColors.OnSurfaceVariant,
    // Tint is composited over surfaces at elevation; black-on-black keeps every surface hue-free.
    surfaceTint = VocabColors.Black,
    // Inverse surfaces (snackbars, tooltips) stay dark too: no white surfaces anywhere.
    inverseSurface = VocabColors.SurfaceContainerHighest,
    inverseOnSurface = VocabColors.OnSurface,
    error = VocabColors.Error,
    onError = VocabColors.Black,
    errorContainer = Color(0xFF2A1A19),
    onErrorContainer = VocabColors.Error,
    outline = VocabColors.Outline,
    outlineVariant = VocabColors.OutlineVariant,
    scrim = VocabColors.Black,
    surfaceBright = VocabColors.SurfaceContainerHighest,
    surfaceDim = VocabColors.Black,
    surfaceContainer = VocabColors.SurfaceContainer,
    surfaceContainerHigh = VocabColors.SurfaceContainerHigh,
    surfaceContainerHighest = VocabColors.SurfaceContainerHighest,
    surfaceContainerLow = VocabColors.SurfaceContainerLow,
    surfaceContainerLowest = VocabColors.SurfaceContainerLowest,
)

/* ------------------------------------------------------------------------------------------------
 * Fonts: bundled OFL assets (Cormorant Garamond + Manrope), loaded via AssetManager.
 * --------------------------------------------------------------------------------------------- */

@Immutable
data class VocabFontFamilies(
    /** Cormorant Garamond: Medium (500), SemiBold (600), Italic (500). */
    val serif: FontFamily,
    /** Manrope: Regular (400), Medium (500), SemiBold (600). */
    val sans: FontFamily,
)

@OptIn(ExperimentalTextApi::class)
fun vocabFontFamilies(assets: AssetManager): VocabFontFamilies {
    val serif = FontFamily(
        Font(path = "fonts/cormorant_garamond_medium.ttf", assetManager = assets, weight = FontWeight.Medium),
        Font(path = "fonts/cormorant_garamond_semibold.ttf", assetManager = assets, weight = FontWeight.SemiBold),
        Font(
            path = "fonts/cormorant_garamond_italic.ttf",
            assetManager = assets,
            weight = FontWeight.Medium,
            style = FontStyle.Italic,
        ),
    )
    val sans = FontFamily(
        Font(path = "fonts/manrope_regular.ttf", assetManager = assets, weight = FontWeight.Normal),
        Font(path = "fonts/manrope_medium.ttf", assetManager = assets, weight = FontWeight.Medium),
        Font(path = "fonts/manrope_semibold.ttf", assetManager = assets, weight = FontWeight.SemiBold),
    )
    return VocabFontFamilies(serif = serif, sans = sans)
}

val LocalVocabFonts = staticCompositionLocalOf<VocabFontFamilies> {
    VocabFontFamilies(serif = FontFamily.Serif, sans = FontFamily.SansSerif)
}

private fun vocabTypography(f: VocabFontFamilies): Typography {
    val base = Typography()
    // Cormorant has a small x-height, so serif sizes run a touch larger than the M3 defaults.
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 60.sp, lineHeight = 66.sp, letterSpacing = (-0.01).em),
        displayMedium = base.displayMedium.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 48.sp, lineHeight = 54.sp, letterSpacing = (-0.01).em),
        displaySmall = base.displaySmall.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = (-0.005).em),
        headlineLarge = base.headlineLarge.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 36.sp, lineHeight = 42.sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 31.sp, lineHeight = 37.sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = f.serif, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 32.sp),
        titleLarge = base.titleLarge.copy(fontFamily = f.sans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = base.titleMedium.copy(fontFamily = f.sans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.01.em),
        titleSmall = base.titleSmall.copy(fontFamily = f.sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.01.em),
        bodyLarge = base.bodyLarge.copy(fontFamily = f.sans, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.005.em),
        bodyMedium = base.bodyMedium.copy(fontFamily = f.sans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.005.em),
        bodySmall = base.bodySmall.copy(fontFamily = f.sans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.01.em),
        labelLarge = base.labelLarge.copy(fontFamily = f.sans, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.02.em),
        labelMedium = base.labelMedium.copy(fontFamily = f.sans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.04.em),
        labelSmall = base.labelSmall.copy(fontFamily = f.sans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.06.em),
    )
}

/** Extra text styles that M3's type scale does not cover. */
@Immutable
data class VocabTextStyles(
    /** Tracked small-caps overline (Manrope SemiBold), e.g. section labels and part of speech. */
    val overline: TextStyle,
    /** Headword in lists (Cormorant Garamond Medium 26 sp). */
    val listHeadword: TextStyle,
    /** Italic serif for example sentences. */
    val example: TextStyle,
)

private fun vocabTextStyles(f: VocabFontFamilies) = VocabTextStyles(
    overline = TextStyle(
        fontFamily = f.sans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.18.em,
    ),
    listHeadword = TextStyle(
        fontFamily = f.serif,
        fontWeight = FontWeight.Medium,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.005).em,
    ),
    example = TextStyle(
        fontFamily = f.serif,
        fontWeight = FontWeight.Medium,
        fontStyle = FontStyle.Italic,
        fontSize = 18.sp,
        lineHeight = 25.sp,
    ),
)

val LocalVocabTextStyles = staticCompositionLocalOf<VocabTextStyles> {
    vocabTextStyles(VocabFontFamilies(serif = FontFamily.Serif, sans = FontFamily.SansSerif))
}

/* ------------------------------------------------------------------------------------------------
 * Shapes and motion.
 * --------------------------------------------------------------------------------------------- */

private val VocabShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

object VocabMotion {
    /** Default UI spring from design.md. */
    fun <T> uiSpring(): SpringSpec<T> =
        spring<T>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)

    /** Ease-out cubic, used by the wallpaper fade echo in previews. */
    val EaseOutCubic: Easing = CubicBezierEasing(0.33f, 1f, 0.68f, 1f)

    const val FADE_OUT_MS = 250
    const val FADE_IN_MS = 350
}

/** The only theme: pure black, monochrome, Cormorant Garamond + Manrope. Ignores system light mode. */
@Composable
fun VocabWallTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val fonts = remember(context) { vocabFontFamilies(context.applicationContext.assets) }
    val typography = remember(fonts) { vocabTypography(fonts) }
    val textStyles = remember(fonts) { vocabTextStyles(fonts) }
    CompositionLocalProvider(
        LocalVocabFonts provides fonts,
        LocalVocabTextStyles provides textStyles,
    ) {
        MaterialTheme(
            colorScheme = VocabDarkScheme,
            typography = typography,
            shapes = VocabShapes,
            content = content,
        )
    }
}
