package com.pavan.kriya.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pavan.kriya.R

object KriyaColors {
    val Background = Color(0xFF05060F)
    val Surface = Color(0xFF0E1020)
    val SurfaceHigh = Color(0xFF161A33)
    val Outline = Color(0x1AFFFFFF) // white at 10%

    val Indigo = Color(0xFF6366F1)
    val Violet = Color(0xFF8B5CF6)
    val Cyan = Color(0xFF22D3EE)
    val Green = Color(0xFF22C55E)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFEF4444)

    val TextPrimary = Color(0xFFF5F6FF)
    val TextSecondary = Color(0xFFB4B8D6)
    val TextTertiary = Color(0xFF8A8FB5)

    // Light theme equivalents
    val LightBackground = Color(0xFFF5F6FC)
    val LightSurface = Color(0xFFFFFFFF)
    val LightSurfaceHigh = Color(0xFFE8EAF6)
    val LightOutline = Color(0x1A0F172A)
    val LightTextPrimary = Color(0xFF0F172A)
    val LightTextSecondary = Color(0xFF475569)
    val LightTextTertiary = Color(0xFF64748B)
}

object KriyaDimens {
    val ScreenMargin = 20.dp
    val CardPadding = 16.dp
    val SectionGap = 24.dp
    val GridGap = 8.dp
    val ChipRadius = 16.dp
    val CardRadius = 24.dp
    val PanelRadius = 28.dp
    val PillRadius = 28.dp
    val MinTouchTarget = 48.dp
}

private val DarkColors = darkColorScheme(
    primary = KriyaColors.Indigo,
    onPrimary = Color.White,
    secondary = KriyaColors.Violet,
    onSecondary = Color.White,
    tertiary = KriyaColors.Cyan,
    onTertiary = Color(0xFF042F2E),
    background = KriyaColors.Background,
    onBackground = KriyaColors.TextPrimary,
    surface = KriyaColors.Surface,
    onSurface = KriyaColors.TextPrimary,
    surfaceVariant = KriyaColors.SurfaceHigh,
    onSurfaceVariant = KriyaColors.TextSecondary,
    outline = KriyaColors.Outline,
    error = KriyaColors.Red
)

private val LightColors = lightColorScheme(
    primary = KriyaColors.Indigo,
    onPrimary = Color.White,
    secondary = KriyaColors.Violet,
    onSecondary = Color.White,
    tertiary = Color(0xFF0891B2),
    onTertiary = Color.White,
    background = KriyaColors.LightBackground,
    onBackground = KriyaColors.LightTextPrimary,
    surface = KriyaColors.LightSurface,
    onSurface = KriyaColors.LightTextPrimary,
    surfaceVariant = KriyaColors.LightSurfaceHigh,
    onSurfaceVariant = KriyaColors.LightTextSecondary,
    outline = KriyaColors.LightOutline,
    error = KriyaColors.Red
)

val KriyaFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
    Font(R.font.noto_sans_telugu, FontWeight.Normal)
)

// Type scale: 1.4x line height, normal letter spacing, nothing below 12sp
val KriyaTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 39.sp,
        letterSpacing = 0.sp
    ),
    titleLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.sp
    ),
    titleSmall = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp
    ),
    bodySmall = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp
    ),
    labelLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    labelMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.sp
    )
)

val KriyaShapes = Shapes(
    small = RoundedCornerShape(KriyaDimens.ChipRadius),
    medium = RoundedCornerShape(KriyaDimens.CardRadius),
    large = RoundedCornerShape(KriyaDimens.CardRadius),
    extraLarge = RoundedCornerShape(KriyaDimens.PanelRadius)
)

@Composable
fun KriyaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KriyaTypography,
        shapes = KriyaShapes,
        content = content
    )
}
