package io.github.peter5235252.manyfold.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peter5235252.manyfold.data.ProviderId

/** Brand mark: four tiles on a softly graded rounded square. Vector-drawn, no bitmaps. */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    background: Color = MaterialTheme.colorScheme.primary,
    foreground: Color = MaterialTheme.colorScheme.onPrimary,
    accent: Color = if (isSystemInDarkTheme()) Color(0xFFFFB38F) else Color(0xFFE8A27C),
) {
    val dark = isSystemInDarkTheme()
    val gradientEnd = if (dark) Color(0xFF58BDAF) else Color(0xFF2F7C68)
    val fourthTile = if (dark) Color(0xFF0F3B2D) else Color(0xFFA8DCC6)
    Canvas(modifier = modifier) {
        val side = size.minDimension
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(background, gradientEnd),
                start = Offset.Zero,
                end = Offset(side, side),
            ),
            size = Size(side, side),
            cornerRadius = CornerRadius(side * 0.24f, side * 0.24f),
        )
        val pad = side * 0.22f
        val gap = side * 0.095f
        val cell = (side - 2 * pad - gap) / 2f
        val radius = CornerRadius(cell * 0.24f, cell * 0.24f)
        drawRoundRect(foreground, Offset(pad, pad), Size(cell, cell), radius)
        drawRoundRect(accent, Offset(pad + cell + gap, pad), Size(cell, cell), radius)
        drawRoundRect(foreground.copy(alpha = 0.88f), Offset(pad, pad + cell + gap), Size(cell, cell), radius)
        drawRoundRect(
            fourthTile,
            Offset(pad + cell + gap, pad + cell + gap),
            Size(cell, cell),
            radius,
        )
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
        ProviderId.LOCAL -> if (dark) Color(0xFFE8C56B) else Color(0xFF8A6210)
        ProviderId.DEMO -> if (dark) Color(0xFF9AA39C) else Color(0xFF5F6862)
    }
}

private fun providerGlyph(provider: ProviderId): String = when (provider) {
    ProviderId.OPENAI -> "O"
    ProviderId.ANTHROPIC -> "C"
    ProviderId.GEMINI -> "G"
    ProviderId.DEEPSEEK -> "D"
    ProviderId.LOCAL -> "L"
    ProviderId.DEMO -> "✦"
}

/** Small tinted provider tile used in the top bar, pickers, settings and message labels. */
@Composable
fun ProviderBadge(
    provider: ProviderId,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    val color = providerColor(provider)
    val alpha = if (isSystemInDarkTheme()) 0.24f else 0.15f
    Box(
        modifier = modifier
            .size(size)
            .background(color.copy(alpha = alpha), RoundedCornerShape(size * 0.32f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = providerGlyph(provider),
            color = color,
            fontSize = (size.value * 0.42f).sp,
            lineHeight = (size.value * 0.46f).sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** Tinted round-square badge with a vector globe. */
@Composable
fun WebBadge(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    container: Color = MaterialTheme.colorScheme.tertiaryContainer,
    tint: Color = MaterialTheme.colorScheme.onTertiaryContainer,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(container, RoundedCornerShape(size * 0.31f)),
        contentAlignment = Alignment.Center,
    ) {
        GlobeGlyph(modifier = Modifier.size(size * 0.56f), color = tint)
    }
}

@Composable
fun GlobeGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val stroke = 1.35.dp.toPx()
        val radius = size.minDimension / 2f - stroke / 2f
        drawCircle(color = color, radius = radius, style = Stroke(stroke))
        drawOval(
            color = color,
            topLeft = Offset(size.width * 0.31f, stroke / 2f),
            size = Size(size.width * 0.38f, size.height - stroke),
            style = Stroke(stroke * 0.9f),
        )
        drawLine(
            color = color,
            start = Offset(stroke / 2f, size.height / 2f),
            end = Offset(size.width - stroke / 2f, size.height / 2f),
            strokeWidth = stroke,
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.13f, size.height * 0.30f),
            end = Offset(size.width * 0.87f, size.height * 0.30f),
            strokeWidth = stroke * 0.8f,
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.13f, size.height * 0.70f),
            end = Offset(size.width * 0.87f, size.height * 0.70f),
            strokeWidth = stroke * 0.8f,
        )
    }
}

/** Terminal-style badge for the paired desktop / shell tool. */
@Composable
fun TerminalBadge(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(container, RoundedCornerShape(size * 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = ">_",
            color = tint,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.36f).sp,
            lineHeight = (size.value * 0.42f).sp,
        )
    }
}

/** Tinted badge with a simple git-branch glyph. */
@Composable
fun GitHubBadge(
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    container: Color = MaterialTheme.colorScheme.tertiaryContainer,
    tint: Color = MaterialTheme.colorScheme.onTertiaryContainer,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(container, RoundedCornerShape(size * 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        GitHubGlyph(modifier = Modifier.size(size * 0.58f), color = tint)
    }
}

@Composable
fun GitHubGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val stroke = 1.6.dp.toPx()
        val r = size.minDimension * 0.11f
        val leftX = size.width * 0.26f
        val rightX = size.width * 0.74f
        val topY = size.height * 0.24f
        val midY = size.height * 0.52f
        val bottomY = size.height * 0.78f
        drawLine(color, Offset(leftX, topY), Offset(leftX, bottomY), strokeWidth = stroke)
        drawLine(color, Offset(leftX, midY), Offset(rightX, midY), strokeWidth = stroke)
        drawLine(color, Offset(rightX, midY), Offset(rightX, topY + size.height * 0.06f), strokeWidth = stroke)
        drawCircle(color, radius = r, center = Offset(leftX, topY))
        drawCircle(color, radius = r, center = Offset(leftX, bottomY))
        drawCircle(color, radius = r, center = Offset(rightX, topY + size.height * 0.06f))
    }
}

@Composable
fun PaperclipGlyph(modifier: Modifier = Modifier, color: Color) {
    Canvas(modifier = modifier) {
        val stroke = 1.8.dp.toPx()
        rotate(degrees = -38f, pivot = Offset(size.width / 2f, size.height / 2f)) {
            drawRoundRect(
                color = color,
                topLeft = Offset(size.width * 0.34f, size.height * 0.10f),
                size = Size(size.width * 0.32f, size.height * 0.78f),
                cornerRadius = CornerRadius(size.width * 0.17f, size.width * 0.17f),
                style = Stroke(stroke),
            )
            drawLine(
                color = color,
                start = Offset(size.width * 0.50f, size.height * 0.27f),
                end = Offset(size.width * 0.50f, size.height * 0.72f),
                strokeWidth = stroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
        }
    }
}
