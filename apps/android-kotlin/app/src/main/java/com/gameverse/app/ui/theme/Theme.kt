package com.gameverse.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * GameVerse brand theme: Deep Black/Charcoal + Electric Purple/Neon Blue (GameVerse-Brand tokens).
 * Dark = light-black + dark grey surfaces. Light = light grey +
 * white surfaces. No colourful accents; silver is the brand accent.
 * Legacy token names (Purple/Violet/...) map onto graphite/silver so
 * every screen follows the palette without per-screen edits.
 */
enum class GvThemeMode { LIGHT, DARK }

data class GvPalette(
    val bg: Color,
    val bgNav: Color,
    val card: Color,
    val card2: Color,
    val line: Color,
    val primary: Color,
    val primary2: Color,
    val accent: Color,
    val text: Color,
    val muted: Color,
    val chipText: Color,
    val navMuted: Color,
    val errorBg: Color,
    val errorText: Color,
    val outline: Color,
    val glow: Color,
    val playStart: Color,
    val playEnd: Color,
    val playText: Color,
)

val GvDarkPalette =
    GvPalette(
        bg = Color(0xFF090B10), bgNav = Color(0xF20D1018),
        card = Color(0xFF141824), card2 = Color(0xFF1D2333),
        line = Color(0xFF2A3145), primary = Color(0xFF7C5CFF),
        primary2 = Color(0xFF35C8FF), accent = Color(0xFF35C8FF),
        text = Color(0xFFFFFFFF), muted = Color(0xFF9AA3B5),
        chipText = Color(0xFFE2E6F0), navMuted = Color(0xFF9AA3B5),
        errorBg = Color(0xFF3A1D22), errorText = Color(0xFFF0B4BC),
        outline = Color(0xFF3D465E), glow = Color(0xFF2E2470),
        playStart = Color(0xFF22E584), playEnd = Color(0xFF35C8FF),
        playText = Color(0xFF04150C),
    )
val GvLightPalette =
    GvPalette(
        bg = Color(0xFFEFF1F6), bgNav = Color(0xF2FFFFFF),
        card = Color(0xFFFFFFFF), card2 = Color(0xFFE6EAF3),
        line = Color(0xFFD8DEEA), primary = Color(0xFF6547E8),
        primary2 = Color(0xFF0B9FD8), accent = Color(0xFF0B7FA8),
        text = Color(0xFF0B0D12), muted = Color(0xFF565E6E),
        chipText = Color(0xFF2E3442), navMuted = Color(0xFF7C8496),
        errorBg = Color(0xFFFBE9EB), errorText = Color(0xFF9C2B3A),
        outline = Color(0xFFAEB8CC), glow = Color(0xFFD8D2FF),
        playStart = Color(0xFF0DBE6E), playEnd = Color(0xFF0B9FD8),
        playText = Color(0xFF04150C),
    )

object GvColors {
    var mode by mutableStateOf(GvThemeMode.DARK)
        private set
    val palette: GvPalette get() = if (mode == GvThemeMode.DARK) GvDarkPalette else GvLightPalette
    val isDark: Boolean get() = mode == GvThemeMode.DARK

    fun applyMode(m: GvThemeMode) {
        mode = m
    }

    val Bg get() = palette.bg
    val BgNav get() = palette.bgNav
    val Card get() = palette.card
    val Card2 get() = palette.card2
    val Line get() = palette.line
    val Purple get() = palette.primary
    val Violet get() = palette.primary2
    val Magenta get() = palette.accent
    val Pink get() = palette.accent
    val Text get() = palette.text
    val Muted get() = palette.muted
    val ChipText get() = palette.chipText
    val NavMuted get() = palette.navMuted
    val Gold get() = palette.accent
    val Sky get() = palette.accent
    val ErrorBg get() = palette.errorBg
    val ErrorText get() = palette.errorText
    val Outline get() = palette.outline
    val Glow get() = palette.glow
    val Accent2 get() = palette.accent

    val PlayText get() = palette.playText
    val PlayStart get() = palette.playStart
    val PrimaryGradient: Brush get() = Brush.horizontalGradient(listOf(palette.primary, palette.primary2))
    val PlayGradient: Brush get() = Brush.horizontalGradient(listOf(palette.playStart, palette.playEnd))
    val CardGradient: Brush get() = Brush.linearGradient(listOf(palette.card2, palette.card))
    val WalletGradient: Brush get() = Brush.linearGradient(listOf(palette.primary, palette.primary2, palette.accent))
    val AvatarGradient: Brush get() = Brush.linearGradient(listOf(palette.primary2, palette.primary))
}

/**
 * Type scale (owner spec): headlines Bold 700, sub-headlines/titles
 * SemiBold 600, body Normal 400 / Medium 500. No Black/ExtraBold in
 * the scale — emphasis comes from size + brand colour, not weight 900.
 */
private val GameVerseTypography =
    Typography(
        headlineLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 28.sp,
                lineHeight = 34.sp,
            ),
        headlineMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                lineHeight = 30.sp,
            ),
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                lineHeight = 26.sp,
            ),
        titleLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 19.sp,
                lineHeight = 24.sp,
            ),
        titleMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                lineHeight = 21.sp,
            ),
        titleSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            ),
        bodyLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            ),
        bodyMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp,
                lineHeight = 21.sp,
            ),
        bodySmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
            ),
        labelLarge =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 19.sp,
            ),
        labelMedium =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            ),
        labelSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
            ),
    )

/**
 * Corner-radius tokens (owner spec): chips 8dp, buttons 10dp,
 * cards 16dp, sheets 20dp, dialogs 24dp. Screens/components should
 * use these tokens instead of ad-hoc radii so the whole app stays
 * on one shape language.
 */
object GvShapes {
    val Chip = RoundedCornerShape(8.dp)
    val Button = RoundedCornerShape(10.dp)
    val Card = RoundedCornerShape(16.dp)
    val Sheet = RoundedCornerShape(20.dp)
    val Dialog = RoundedCornerShape(24.dp)

    /** Bottom-nav selected indicator pill (32dp tall, fully rounded). */
    val NavIndicator = RoundedCornerShape(16.dp)
}

/**
 * Material3 shape slots mapped onto [GvShapes]: extraSmall = chips /
 * small controls, small = buttons / fields, medium = cards,
 * large = sheets, extraLarge = dialogs / large sheets.
 */
private val GameVerseShapes =
    Shapes(
        extraSmall = GvShapes.Chip,
        small = GvShapes.Button,
        medium = GvShapes.Card,
        large = GvShapes.Sheet,
        extraLarge = GvShapes.Dialog,
    )

@Composable
fun GameVerseTheme(
    mode: GvThemeMode = GvColors.mode,
    content: @Composable () -> Unit
) {
    GvColors.applyMode(mode)
    val p = GvColors.palette
    val scheme =
        if (mode == GvThemeMode.DARK) {
            darkColorScheme(
                primary = p.primary2, onPrimary = Color.White, secondary = p.accent,
                onSecondary = Color(0xFF17171A), tertiary = p.accent,
                background = p.bg, onBackground = p.text, surface = p.card,
                onSurface = p.text, surfaceVariant = p.card2, onSurfaceVariant = p.muted,
                outline = p.line, error = p.errorText, onError = p.errorBg,
            )
        } else {
            lightColorScheme(
                primary = p.primary, onPrimary = Color.White, secondary = p.accent,
                onSecondary = Color.White, tertiary = p.accent,
                background = p.bg, onBackground = p.text, surface = p.card,
                onSurface = p.text, surfaceVariant = p.card2, onSurfaceVariant = p.muted,
                outline = p.line, error = p.errorText, onError = p.errorBg,
            )
        }
    MaterialTheme(colorScheme = scheme, typography = GameVerseTypography, shapes = GameVerseShapes, content = content)
}
