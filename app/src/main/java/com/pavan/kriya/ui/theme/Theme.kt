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
    val Indigo = Color(0xFF4F46E5)
    val Violet = Color(0xFF8B5CF6)
    val Cyan = Color(0xFF22D3EE)
    val Amber = Color(0xFFF59E0B)
    val Green = Color(0xFF22C55E)
    val Red = Color(0xFFEF4444)
    val AmoledBlack = Color(0xFF000000)
    val DarkSurface = Color(0xFF0B0E17)
    val DarkSurfaceVariant = Color(0xFF141826)
    val LightBackground = Color(0xFFF6F7FB)
    val LightSurface = Color(0xFFFFFFFF)
}

private val AmoledDarkColors = darkColorScheme(
    primary = KriyaColors.Indigo,
    onPrimary = Color.White,
    secondary = KriyaColors.Violet,
    onSecondary = Color.White,
    tertiary = KriyaColors.Cyan,
    onTertiary = Color(0xFF042F2E),
    background = KriyaColors.AmoledBlack,
    onBackground = Color(0xFFF8FAFC),
    surface = KriyaColors.DarkSurface,
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = KriyaColors.DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFF94A3B8),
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
    onBackground = Color(0xFF0F172A),
    surface = KriyaColors.LightSurface,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    error = KriyaColors.Red
)

val KriyaFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
    Font(R.font.noto_sans_telugu, FontWeight.Normal)
)

// Generous line heights so Telugu vowel signs and subscripts never clip
val KriyaTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 36.sp
    ),
    titleLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 30.sp
    ),
    titleMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 26.sp
    ),
    titleSmall = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 26.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    bodySmall = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = KriyaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 18.sp
    )
)

val KriyaShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun KriyaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) AmoledDarkColors else LightColors
    MaterialTheme(
        colorScheme = colorScheme,
        typography = KriyaTypography,
        shapes = KriyaShapes,
        content = content
    )
}
