package io.github.peter5235252.manyfold.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Fixed brand palette. Dynamic color is intentionally not used: it adds
// wallpaper-extraction work at startup and makes rendering less predictable.
val BrandGreen = Color(0xFF1F5F4A)
val BrandMint = Color(0xFF8AD8B6)
val BrandOrange = Color(0xFFB4532A)
val BrandApricot = Color(0xFFFFB38F)
val BrandBlue = Color(0xFF3F5F8B)
val BrandPurple = Color(0xFF6B4E9B)
val BrandGold = Color(0xFF9A6B12)

private val LightColors = lightColorScheme(
    primary = BrandGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3EBDD),
    onPrimaryContainer = Color(0xFF0A2B1F),
    secondary = BrandOrange,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE0D2),
    onSecondaryContainer = Color(0xFF3C1405),
    tertiary = BrandBlue,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD5E3FF),
    onTertiaryContainer = Color(0xFF0B284C),
    background = Color(0xFFF7F4EC),
    onBackground = Color(0xFF1B1D19),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF1B1D19),
    surfaceVariant = Color(0xFFECE7DB),
    onSurfaceVariant = Color(0xFF4B4F48),
    outline = Color(0xFFC9C3B6),
    outlineVariant = Color(0xFFE3DED2),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = BrandMint,
    onPrimary = Color(0xFF003825),
    primaryContainer = Color(0xFF174C3A),
    onPrimaryContainer = Color(0xFFC6F2DC),
    secondary = BrandApricot,
    onSecondary = Color(0xFF5A1F04),
    secondaryContainer = Color(0xFF7A3214),
    onSecondaryContainer = Color(0xFFFFDBCA),
    tertiary = Color(0xFFA8C7FA),
    onTertiary = Color(0xFF0B2D52),
    tertiaryContainer = Color(0xFF27476F),
    onTertiaryContainer = Color(0xFFD5E3FF),
    background = Color(0xFF0F1210),
    onBackground = Color(0xFFE4E6E0),
    surface = Color(0xFF151A17),
    onSurface = Color(0xFFE4E6E0),
    surfaceVariant = Color(0xFF242B26),
    onSurfaceVariant = Color(0xFFC2C9C1),
    outline = Color(0xFF8C948C),
    outlineVariant = Color(0xFF3B443E),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 25.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
    ),
)

@Composable
fun ManyfoldTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
    ) {
        // Surface provides LocalContentColor (white-ish in dark mode), so Text
        // and Icon default colors stay legible without repeating color at each call.
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            content = content,
        )
    }
}
