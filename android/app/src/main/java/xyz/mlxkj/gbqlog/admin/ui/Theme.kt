package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Teal = Color(0xFF0F766E)
val TealLight = Color(0xFFCCFBF1)
val BlueAccent = Color(0xFF1F6FEB)
val Ink = Color(0xFF0F172A)
val Muted = Color(0xFF64748B)
val Subtle = Color(0xFF94A3B8)
val Bg = Color(0xFFF1F5F9)
val Line = Color(0xFFE2E8F0)
val SurfaceAlt = Color(0xFFF8FAFC)
val SuccessBg = Color(0xFFDCFCE7)
val SuccessText = Color(0xFF15803D)
val WarnBg = Color(0xFFFEF3C7)
val WarnText = Color(0xFFB45309)
val Danger = Color(0xFFDC2626)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = TealLight,
    onPrimaryContainer = Teal,
    secondary = BlueAccent,
    onSecondary = Color.White,
    background = Bg,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Bg,
    onSurfaceVariant = Muted,
    outline = Line,
    outlineVariant = Line,
    error = Danger,
    onError = Color.White
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8),
    small = RoundedCornerShape(12),
    medium = RoundedCornerShape(16),
    large = RoundedCornerShape(20),
    extraLarge = RoundedCornerShape(24)
)

private val AppTypography = Typography(
    titleLarge = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink, lineHeight = 32.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Ink, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, color = Ink, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, color = Ink, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, color = Muted, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Muted),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
)

@Composable
fun GbqlogTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        shapes = AppShapes,
        typography = AppTypography,
        content = content
    )
}