package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Renders parsed Markdown blocks. All block parsing happens once when a reply
 * settles; table cells, inline styles and highlighted code are remembered so
 * scrolling never re-parses Markdown.
 */
@Composable
internal fun MarkdownContent(
    blocks: List<ContentBlock>,
    textColor: Color,
    hideDesktopExec: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val palette = remember(textColor, scheme.primary, scheme.surfaceVariant, scheme.onSurface) {
        InlinePalette(
            text = textColor,
            link = scheme.primary,
            codeBackground = scheme.surfaceVariant,
            codeText = scheme.onSurface,
        )
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (block in blocks) {
            when (block) {
                is ContentBlock.Prose -> ProseBlock(block, palette, textColor)
                is ContentBlock.Heading -> HeadingBlock(block, palette, textColor)
                is ContentBlock.Code -> if (!(hideDesktopExec && block.isDesktopExec())) CodeBlock(block.language, block.code)
                is ContentBlock.Table -> TableBlock(block, palette, textColor)
                is ContentBlock.ListBlock -> ListBlockView(block, palette, textColor)
                is ContentBlock.Quote -> QuoteBlock(block, palette, textColor)
                is ContentBlock.Callout -> CalloutBlock(block, palette)
                ContentBlock.Divider -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = scheme.outlineVariant,
                )
            }
        }
    }
}

private val BODY_STYLE = TextStyle(fontSize = 15.5.sp, lineHeight = 23.sp)

@Composable
private fun ProseBlock(block: ContentBlock.Prose, palette: InlinePalette, textColor: Color) {
    val annotated = remember(block.text, palette) { buildInlineMarkdown(block.text, palette) }
    Text(text = annotated, style = BODY_STYLE, color = textColor)
}

@Composable
private fun HeadingBlock(block: ContentBlock.Heading, palette: InlinePalette, textColor: Color) {
    val style = when (block.level) {
        1 -> MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
        2 -> MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp)
        3 -> MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 23.sp)
        else -> MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, lineHeight = 22.sp)
    }
    val annotated = remember(block.text, palette, block.level) {
        buildInlineMarkdown(block.text, palette, SpanStyle(fontWeight = FontWeight.Bold))
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = if (block.level <= 2) 4.dp else 2.dp),
    ) {
        Text(text = annotated, style = style, color = textColor)
        if (block.level <= 2) {
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun QuoteBlock(block: ContentBlock.Quote, palette: InlinePalette, textColor: Color) {
    val annotated = remember(block.text, palette) {
        buildInlineMarkdown(block.text, palette, SpanStyle(fontStyle = FontStyle.Italic))
    }
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = annotated,
            style = BODY_STYLE.copy(fontSize = 15.sp, lineHeight = 22.sp),
            color = textColor.copy(alpha = 0.82f),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CalloutBlock(block: ContentBlock.Callout, palette: InlinePalette) {
    val scheme = MaterialTheme.colorScheme
    val accent = when (block.kind) {
        CalloutKind.NOTE, CalloutKind.TIP -> scheme.primary
        CalloutKind.IMPORTANT -> scheme.tertiary
        CalloutKind.WARNING, CalloutKind.CAUTION -> scheme.secondary
    }
    val title = block.kind.name.lowercase().replaceFirstChar { it.uppercase() }
    val body = remember(block.text, palette) { buildInlineMarkdown(block.text, palette) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = accent.copy(alpha = 0.12f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.22f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).background(accent, CircleShape))
                Spacer(Modifier.width(7.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (block.text.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = body,
                    style = BODY_STYLE.copy(fontSize = 15.sp, lineHeight = 22.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun ListBlockView(block: ContentBlock.ListBlock, palette: InlinePalette, textColor: Color) {
    val markers = remember(block) { listMarkers(block) }
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        block.items.forEachIndexed { index, item ->
            val depth = item.depth.coerceIn(0, 3)
            val annotated = remember(item.text, palette) { buildInlineMarkdown(item.text, palette) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = (depth * 12).dp),
                verticalAlignment = Alignment.Top,
            ) {
                when {
                    item.checked != null -> {
                        Box(modifier = Modifier.padding(top = 4.dp)) {
                            TaskCheckbox(checked = item.checked)
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    block.ordered -> {
                        Text(
                            text = markers[index],
                            style = BODY_STYLE.copy(fontWeight = FontWeight.SemiBold),
                            color = scheme.primary,
                            modifier = Modifier.widthIn(min = 24.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    else -> {
                        Text(
                            text = markers[index],
                            style = BODY_STYLE,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.widthIn(min = 14.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
                Text(
                    text = annotated,
                    style = BODY_STYLE,
                    color = textColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Bullet glyphs by nesting depth, or per-depth auto-incrementing numbers. */
internal fun listMarkers(block: ContentBlock.ListBlock): List<String> {
    if (!block.ordered) {
        return block.items.map { item ->
            when (item.depth.coerceIn(0, 3)) {
                0 -> "•"
                1 -> "◦"
                2 -> "▪"
                else -> "·"
            }
        }
    }
    val counters = IntArray(4)
    return block.items.map { item ->
        val depth = item.depth.coerceIn(0, 3)
        for (deeper in depth + 1..3) counters[deeper] = 0
        if (counters[depth] == 0) {
            counters[depth] = if (depth == 0) block.start else 1
        } else {
            counters[depth] += 1
        }
        "${counters[depth]}."
    }
}

@Composable
private fun TaskCheckbox(checked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Canvas(modifier = Modifier.size(14.dp)) {
        val strokeWidth = 1.6.dp.toPx()
        val strokeColor = if (checked) scheme.primary else scheme.onSurfaceVariant
        drawRoundRect(
            color = strokeColor,
            size = size,
            cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
            style = Stroke(width = strokeWidth),
        )
        if (checked) {
            val tick = Path().apply {
                moveTo(size.width * 0.22f, size.height * 0.52f)
                lineTo(size.width * 0.42f, size.height * 0.72f)
                lineTo(size.width * 0.80f, size.height * 0.28f)
            }
            drawPath(
                path = tick,
                color = scheme.primary,
                style = Stroke(width = strokeWidth + 0.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

// ---- Tables ---------------------------------------------------------------

@Composable
private fun TableBlock(table: ContentBlock.Table, palette: InlinePalette, textColor: Color) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val windowWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val available = (windowWidthDp - 28.dp).coerceAtLeast(200.dp)
    val widths = remember(table, available) { computeColumnWidths(table, available) }
    val tableWidth = remember(widths) { widths.fold(0.dp) { acc, width -> acc + width } }
    val headerCells = remember(table.headers, palette) {
        table.headers.map { buildInlineMarkdown(it, palette, SpanStyle(fontWeight = FontWeight.SemiBold)) }
    }
    val bodyCells = remember(table.rows, palette) {
        table.rows.map { row -> row.map { buildInlineMarkdown(it, palette) } }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column(modifier = Modifier.width(tableWidth)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(scheme.surfaceContainerHighest.copy(alpha = 0.85f)),
                ) {
                    headerCells.forEachIndexed { column, annotated ->
                        TableCell(
                            text = annotated,
                            width = widths[column],
                            alignment = table.alignments.getOrElse(column) { TableAlignment.NONE },
                            color = textColor,
                            header = true,
                        )
                    }
                }
                HorizontalDivider(color = scheme.outlineVariant)
                bodyCells.forEachIndexed { rowIndex, row ->
                    if (rowIndex > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (rowIndex % 2 == 1) scheme.surfaceContainerHigh.copy(alpha = 0.42f) else Color.Transparent,
                            ),
                    ) {
                        row.forEachIndexed { column, annotated ->
                            TableCell(
                                text = annotated,
                                width = widths[column],
                                alignment = table.alignments.getOrElse(column) { TableAlignment.NONE },
                                color = textColor,
                                header = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableCell(
    text: AnnotatedString,
    width: Dp,
    alignment: TableAlignment,
    color: Color,
    header: Boolean,
) {
    val textAlign = when (alignment) {
        TableAlignment.CENTER -> TextAlign.Center
        TableAlignment.RIGHT -> TextAlign.End
        else -> TextAlign.Start
    }
    Box(modifier = Modifier.width(width).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontWeight = if (header) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = color,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Picks column widths from visible text length, capped so one long cell cannot
 * dominate the table. Wide tables scroll horizontally; narrow tables stretch
 * to fill the available width.
 */
internal fun computeColumnWidths(table: ContentBlock.Table, available: Dp): List<Dp> {
    val count = table.headers.size.coerceAtLeast(1)
    val raw = FloatArray(count) { column ->
        var longest = visibleMarkdownLength(table.headers.getOrElse(column) { "" })
        for (row in table.rows) {
            longest = maxOf(longest, visibleMarkdownLength(row.getOrElse(column) { "" }))
        }
        (longest * 7.4f + 24f).coerceIn(72f, 220f)
    }
    val target = maxOf(available.value, raw.sum())
    if (target > raw.sum()) {
        val extra = (target - raw.sum()) / count
        for (i in raw.indices) raw[i] += extra
    }
    return raw.map { it.dp }
}

private fun visibleMarkdownLength(markdown: String): Int {
    if (markdown.isEmpty()) return 0
    var text = markdown.replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
    text = text.replace(Regex("[`*_~]"), "")
    return text.length.coerceIn(0, 48)
}

// ---- Code blocks ----------------------------------------------------------

@Composable
internal fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme
    val highlighted = remember(code, language, scheme.primary, scheme.secondary, scheme.onSurfaceVariant, scheme.tertiary, scheme.onSurface) {
        buildHighlightedCode(
            code = code,
            language = language,
            plain = scheme.onSurface,
            keyword = scheme.primary,
            string = scheme.secondary,
            comment = scheme.onSurfaceVariant.copy(alpha = 0.72f),
            number = scheme.tertiary,
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = scheme.surfaceContainerHighest,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = language.ifBlank { "code" }.lowercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(code.trimEnd('\n'))) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Copy", style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    text = highlighted,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    ),
                    softWrap = false,
                )
            }
        }
    }
}

private fun buildHighlightedCode(
    code: String,
    language: String,
    plain: Color,
    keyword: Color,
    string: Color,
    comment: Color,
    number: Color,
): AnnotatedString {
    val source = code.trimEnd('\n')
    if (source.isEmpty()) return AnnotatedString("")
    val tokens = highlightCode(source, language)
    if (tokens.size == 1 && tokens[0].type == CodeTokenType.PLAIN) {
        return AnnotatedString(source, spanStyles = listOf(androidx.compose.ui.text.AnnotatedString.Range(SpanStyle(color = plain), 0, source.length)))
    }
    val builder = AnnotatedString.Builder()
    for (token in tokens) {
        val span = when (token.type) {
            CodeTokenType.PLAIN -> null
            CodeTokenType.KEYWORD -> SpanStyle(color = keyword, fontWeight = FontWeight.Medium)
            CodeTokenType.STRING -> SpanStyle(color = string)
            CodeTokenType.COMMENT -> SpanStyle(color = comment, fontStyle = FontStyle.Italic)
            CodeTokenType.NUMBER -> SpanStyle(color = number)
        }
        builder.withSpan(span, token.text)
    }
    return builder.toAnnotatedString()
}

private fun AnnotatedString.Builder.withSpan(span: SpanStyle?, text: String) {
    if (span == null) {
        append(text)
    } else {
        val start = length
        append(text)
        addStyle(span, start, length)
    }
}
