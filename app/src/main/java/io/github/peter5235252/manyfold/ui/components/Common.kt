package io.github.peter5235252.manyfold.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import io.github.peter5235252.manyfold.data.ProviderId

/** Brand mark: four tiles on a rounded square. Drawn once, no bitmap assets. */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.primary,
    foreground: Color = MaterialTheme.colorScheme.onPrimary,
    accent: Color = if (isSystemInDarkTheme()) Color(0xFFFFB38F) else Color(0xFFE8A27C),
) {
    Canvas(modifier = modifier) {
        val side = size.minDimension
        drawRoundRect(
            color = background,
            size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.24f, side * 0.24f),
        )
        val pad = side * 0.22f
        val gap = side * 0.095f
        val cell = (side - 2 * pad - gap) / 2f
        val radius = CornerRadius(cell * 0.24f, cell * 0.24f)
        drawRoundRect(foreground, Offset(pad, pad), Size(cell, cell), radius)
        drawRoundRect(accent, Offset(pad + cell + gap, pad), Size(cell, cell), radius)
        drawRoundRect(foreground.copy(alpha = 0.86f), Offset(pad, pad + cell + gap), Size(cell, cell), radius)
        drawRoundRect(foreground.copy(alpha = 0.58f), Offset(pad + cell + gap, pad + cell + gap), Size(cell, cell), radius)
    }
}

@Composable
fun providerColor(provider: ProviderId): Color {
    val dark = isSystemInDarkTheme()
    return when (provider) {
        ProviderId.OPENAI -> if (dark) Color(0xFF8AD8B6) else Color(0xFF1F5F4A)
        ProviderId.ANTHROPIC -> if (dark) Color(0xFFFFB38F) else Color(0xFFB4532A)
        ProviderId.GEMINI -> if (dark) Color(0xFFA8C7FA) else Color(0xFF3F5F8B)
        ProviderId.DEEPSEEK -> if (dark) Color(0xFFC9B6F2) else Color(0xFF6B4E9B)
        ProviderId.LOCAL -> if (dark) Color(0xFFE8C56B) else Color(0xFF9A6B12)
        ProviderId.DEMO -> if (dark) Color(0xFF9AA39C) else Color(0xFF5F6862)
    }
}
