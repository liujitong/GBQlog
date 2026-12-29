package xyz.mlxkj.gbqlog.admin.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class AppThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"),
    LIGHT("light", "浅色"),
    DARK("dark", "深色");

    companion object {
        fun fromKey(key: String?): AppThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

enum class AccentChoice(
    val key: String,
    val label: String,
    val primary: Color,
    val lightContainer: Color
) {
    BLUE("blue", "海蓝", Color(0xFF1D6FE0), Color(0xFFDBEAFE)),
    TEAL("teal", "松石绿", Color(0xFF0F766E), Color(0xFFCCFBF1)),
    INDIGO("indigo", "靛青", Color(0xFF4F46E5), Color(0xFFE0E7FF)),
    GREEN("green", "森绿", Color(0xFF15803D), Color(0xFFDCFCE7)),
    ORANGE("orange", "琥珀", Color(0xFFC2660A), Color(0xFFFEF3C7)),
    ROSE("rose", "玫瑰", Color(0xFFBE123C), Color(0xFFFFE4E6));

    companion object {
        fun fromKey(key: String?): AccentChoice = entries.firstOrNull { it.key == key } ?: BLUE
    }
}

data class AppPalette(
    val primary: Color,
    val primaryContainer: Color,
    val onPrimary: Color,
    val secondary: Color,
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    val subtle: Color,
    val successBg: Color,
    val successText: Color,
    val warnBg: Color,
    val warnText: Color,
    val danger: Color,
    val dangerBg: Color,
    val segmentBg: Color,
    val isDark: Boolean
)

private fun paletteFor(accent: AccentChoice, dark: Boolean): AppPalette {
    return if (!dark) {
        val p = accent.primary
        AppPalette(
            primary = p,
            primaryContainer = accent.lightContainer,
            onPrimary = Color.White,
            secondary = Color(0xFF1F6FEB),
            background = Color(0xFFF1F5F9),
            surface = Color.White,
            surfaceAlt = Color(0xFFF8FAFC),
            line = Color(0xFFE2E8F0),
            ink = Color(0xFF0F172A),
            muted = Color(0xFF64748B),
            subtle = Color(0xFF94A3B8),
            successBg = Color(0xFFDCFCE7),
            successText = Color(0xFF15803D),
            warnBg = Color(0xFFFEF3C7),
            warnText = Color(0xFFB45309),
            danger = Color(0xFFDC2626),
            dangerBg = Color(0xFFFEE2E2),
            segmentBg = Color(0xFFE8EEF5),
            isDark = false
        )
    } else {
        val p = accent.primary
        val surface = Color(0xFF111B2E)
        val primary = when (accent) {
            AccentChoice.BLUE -> Color(0xFF6DB2FF)
            AccentChoice.TEAL -> Color(0xFF5EEAD4)
            AccentChoice.INDIGO -> Color(0xFFA5B4FC)
            AccentChoice.GREEN -> Color(0xFF86EFAC)
            AccentChoice.ORANGE -> Color(0xFFFBBF24)
            AccentChoice.ROSE -> Color(0xFFFDA4AF)
        }
        AppPalette(
            primary = primary,
            primaryContainer = p.copy(alpha = 0.24f).compositeOver(surface),
            onPrimary = Color(0xFF0B1220),
            secondary = Color(0xFF7DD3FC),
            background = Color(0xFF0B1220),
            surface = surface,
            surfaceAlt = Color(0xFF162235),
            line = Color(0xFF243247),
            ink = Color(0xFFE8EEF7),
            muted = Color(0xFFA3B2C7),
            subtle = Color(0xFF7D8FA8),
            successBg = Color(0xFF103226),
            successText = Color(0xFF6EE7B7),
            warnBg = Color(0xFF3A2A0F),
            warnText = Color(0xFFFCD34D),
            danger = Color(0xFFF87171),
            dangerBg = Color(0xFF3A1717),
            segmentBg = Color(0xFF1B2940),
            isDark = true
        )
    }
}

val LocalAppPalette = staticCompositionLocalOf { paletteFor(AccentChoice.BLUE, false) }

val Teal: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.primary
val TealLight: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.primaryContainer
val BlueAccent: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.secondary
val Ink: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.ink
val Muted: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.muted
val Subtle: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.subtle
val Bg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.background
val CardBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.surface
val Line: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.line
val SurfaceAlt: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.surfaceAlt
val SuccessBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.successBg
val SuccessText: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.successText
val WarnBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.warnBg
val WarnText: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.warnText
val Danger: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.danger
val DangerBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.dangerBg
val SegmentBg: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.segmentBg
val OnAccent: Color
    @Composable @ReadOnlyComposable get() = LocalAppPalette.current.onPrimary

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8),
    small = RoundedCornerShape(12),
    medium = RoundedCornerShape(16),
    large = RoundedCornerShape(20),
    extraLarge = RoundedCornerShape(24)
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
)

@Composable
fun GbqlogTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    accent: AccentChoice = AccentChoice.BLUE,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val palette = paletteFor(accent, dark)
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.primaryContainer,
            onPrimaryContainer = palette.ink,
            secondary = palette.secondary,
            onSecondary = palette.onPrimary,
            background = palette.background,
            onBackground = palette.ink,
            surface = palette.surface,
            onSurface = palette.ink,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.muted,
            outline = palette.line,
            outlineVariant = palette.line,
            error = palette.danger,
            onError = palette.onPrimary
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            primaryContainer = palette.primaryContainer,
            onPrimaryContainer = palette.primary,
            secondary = palette.secondary,
            onSecondary = palette.onPrimary,
            background = palette.background,
            onBackground = palette.ink,
            surface = palette.surface,
            onSurface = palette.ink,
            surfaceVariant = palette.surfaceAlt,
            onSurfaceVariant = palette.muted,
            outline = palette.line,
            outlineVariant = palette.line,
            error = palette.danger,
            onError = palette.onPrimary
        )
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = palette.background.toArgb()
            window.navigationBarColor = palette.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(
        LocalAppPalette provides palette,
        LocalContentColor provides palette.ink
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = AppShapes,
            typography = AppTypography,
            content = content
        )
    }
}
