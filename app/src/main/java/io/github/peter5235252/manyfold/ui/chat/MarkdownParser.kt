package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle

internal enum class TableAlignment { NONE, LEFT, CENTER, RIGHT }

internal enum class CalloutKind { NOTE, TIP, IMPORTANT, WARNING, CAUTION }

internal sealed interface ContentBlock {
    data class Prose(val text: String) : ContentBlock
    data class Heading(val level: Int, val text: String) : ContentBlock
    data class Code(val language: String, val code: String) : ContentBlock
    data class Table(
        val headers: List<String>,
        val alignments: List<TableAlignment>,
        val rows: List<List<String>>,
    ) : ContentBlock
    data class ListBlock(
        val ordered: Boolean,
        val start: Int,
        val items: List<ListItem>,
    ) : ContentBlock
    data class Quote(val text: String) : ContentBlock
    data class Callout(val kind: CalloutKind, val text: String) : ContentBlock
    data object Divider : ContentBlock
}

internal data class ListItem(
    val text: String,
    val depth: Int = 0,
    val checked: Boolean? = null,
)

internal fun ContentBlock.Code.isDesktopExec(): Boolean {
    val tag = language.trim().substringBefore(' ').lowercase().replace('_', '-')
    return tag == "desktop-exec" || tag == "desktop-exec-command"
}

private val FENCE_RE = Regex("^ {0,3}(`{3,}|~{3,})[ \\t]*(.*)$")
private val HEADING_RE = Regex("^(#{1,6})[ \\t]+(.*)$")
private val UNORDERED_LIST_RE = Regex("^([ \\t]*)([-+*])[ \\t]+(.*)$")
private val ORDERED_LIST_RE = Regex("^([ \\t]*)(\\d{1,9})[.)][ \\t]+(.*)$")
private val TASK_RE = Regex("^\\[([ xX])][ \\t]+(.*)$")
private val CALLOUT_RE = Regex("^\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)][ \\t]*(.*)$", RegexOption.IGNORE_CASE)
private val SETEXT_RE = Regex("^ {0,3}(=+|-+)[ \\t]*$")
private val TABLE_DELIMITER_CELL_RE = Regex("^:?-+:?$")
private val HR_RE = Regex("^([-*_][ \\t]*){3,}$")

/**
 * Small, AI-oriented Markdown block parser. It intentionally supports the
 * subset models actually emit in chat: headings, paragraphs, fenced code,
 * GFM pipe tables, lists (including tasks and nesting), blockquotes, GitHub
 * callouts and thematic breaks. No HTML, no images, no reference links.
 */
internal fun parseContentBlocks(text: String): List<ContentBlock> {
    if (text.isBlank()) return emptyList()
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val blocks = ArrayList<ContentBlock>(8)
    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // Fenced code block (``` or ~~~). An unclosed fence consumes the rest.
        val fence = FENCE_RE.matchEntire(raw)
        if (fence != null) {
            val marker = fence.groupValues[1]
            val fenceChar = marker[0]
            val fenceLength = marker.length
            val language = fence.groupValues[2].trim().substringBefore(' ').take(24)
            val code = StringBuilder()
            var j = i + 1
            while (j < lines.size) {
                val candidate = lines[j].trim()
                if (candidate.length >= fenceLength && candidate.all { it == fenceChar }) break
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[j])
                j++
            }
            blocks += ContentBlock.Code(language, code.toString())
            i = if (j < lines.size) j + 1 else lines.size
            continue
        }

        // Thematic break. Checked before lists so "* * *" is not a bullet.
        if (HR_RE.matches(trimmed)) {
            blocks += ContentBlock.Divider
            i++
            continue
        }

        // ATX heading.
        val heading = HEADING_RE.matchEntire(trimmed)
        if (heading != null) {
            val level = heading.groupValues[1].length
            val content = heading.groupValues[2].replace(Regex("[ \\t]+#+[ \\t]*$"), "").trim()
            if (content.isNotEmpty()) blocks += ContentBlock.Heading(level, content)
            i++
            continue
        }

        // Blockquote, optionally a GitHub-style callout: > [!NOTE] ...
        if (trimmed.startsWith(">")) {
            val quoted = ArrayList<String>()
            var j = i
            while (j < lines.size && lines[j].trim().startsWith(">")) {
                val stripped = lines[j].trim().removePrefix(">").let { if (it.startsWith(" ")) it.substring(1) else it }
                quoted += stripped
                j++
            }
            val quoteText = quoted.joinToString("\n").trim()
            if (quoteText.isNotEmpty()) blocks += parseQuote(quoteText)
            i = j
            continue
        }

        // GFM pipe table: header row + delimiter row with matching cell count.
        if (raw.contains('|') && i + 1 < lines.size) {
            val headers = splitTableRow(raw)
            val alignments = parseTableDelimiter(lines[i + 1], headers.size)
            if (alignments != null) {
                val rows = ArrayList<List<String>>()
                var j = i + 2
                while (j < lines.size) {
                    val rowLine = lines[j]
                    if (rowLine.isBlank() || !rowLine.contains('|')) break
                    if (startsWithBlock(rowLine, j, lines)) break
                    val cells = splitTableRow(rowLine)
                    rows += List(headers.size) { col -> cells.getOrElse(col) { "" } }
                    j++
                }
                blocks += ContentBlock.Table(headers, alignments, rows)
                i = j
                continue
            }
        }

        // Unordered, task or ordered list.
        val unordered = UNORDERED_LIST_RE.matchEntire(raw)
        val ordered = if (unordered == null) ORDERED_LIST_RE.matchEntire(raw) else null
        if (unordered != null || ordered != null) {
            val isOrdered = ordered != null
            val start = if (ordered != null) ordered.groupValues[2].toIntOrNull() ?: 1 else 1
            val items = ArrayList<ListItem>()
            var j = i
            while (j < lines.size) {
                val line = lines[j]
                if (line.isBlank()) break
                val m = if (isOrdered) ORDERED_LIST_RE.matchEntire(line) else UNORDERED_LIST_RE.matchEntire(line)
                if (m == null) {
                    // Indented continuation of the previous item.
                    val indented = line.firstOrNull().let { it == ' ' || it == '\t' }
                    if (items.isNotEmpty() && indented && !startsWithBlock(line, j, lines)) {
                        val last = items.removeAt(items.lastIndex)
                        items += last.copy(text = last.text + "\n" + line.trim())
                        j++
                        continue
                    }
                    break
                }
                val indent = m.groupValues[1].sumOf { if (it == '\t') 4 else 1 }
                var depth = when {
                    indent >= 6 -> 3
                    indent >= 4 -> 2
                    indent >= 2 -> 1
                    else -> 0
                }
                var content = m.groupValues[3].trimEnd()
                var checked: Boolean? = null
                if (!isOrdered) {
                    val task = TASK_RE.matchEntire(content)
                    if (task != null) {
                        checked = task.groupValues[1] != " "
                        content = task.groupValues[2].trimEnd()
                    }
                }
                items += ListItem(text = content, depth = depth, checked = checked)
                j++
            }
            if (items.isNotEmpty()) {
                val baseDepth = items.minOf { it.depth }
                val normalized = if (baseDepth > 0) items.map { it.copy(depth = (it.depth - baseDepth).coerceIn(0, 3)) } else items
                blocks += ContentBlock.ListBlock(isOrdered, start, normalized)
            }
            i = if (j > i) j else i + 1
            continue
        }

        // Setext heading: a single line underlined with === or ---.
        if (i + 1 < lines.size) {
            val underline = SETEXT_RE.matchEntire(lines[i + 1])
            if (underline != null && !startsWithBlock(raw, i, lines)) {
                val level = if (underline.groupValues[1].startsWith("=")) 1 else 2
                blocks += ContentBlock.Heading(level, trimmed)
                i += 2
                continue
            }
        }

        // Paragraph: gather soft-wrapped lines until blank or a new block.
        val paragraph = ArrayList<String>()
        var j = i
        while (j < lines.size) {
            val line = lines[j]
            if (line.isBlank()) break
            if (j > i && startsWithBlock(line, j, lines)) break
            paragraph += line.trimEnd()
            j++
        }
        val prose = paragraph.joinToString("\n").trim()
        if (prose.isNotEmpty()) blocks += ContentBlock.Prose(prose)
        i = if (j > i) j else i + 1
    }
    return blocks
}

private fun startsWithBlock(line: String, index: Int, lines: List<String>): Boolean {
    val trimmed = line.trim()
    if (trimmed.isEmpty()) return false
    if (FENCE_RE.matchEntire(line) != null) return true
    if (HR_RE.matches(trimmed)) return true
    if (HEADING_RE.matchEntire(trimmed) != null) return true
    if (trimmed.startsWith(">")) return true
    if (UNORDERED_LIST_RE.matchEntire(line) != null) return true
    if (ORDERED_LIST_RE.matchEntire(line) != null) return true
    if (line.contains('|') && index + 1 < lines.size) {
        val cells = splitTableRow(line)
        if (parseTableDelimiter(lines[index + 1], cells.size) != null) return true
    }
    return false
}

private fun parseQuote(text: String): ContentBlock {
    val firstLine = text.lineSequence().first()
    val callout = CALLOUT_RE.matchEntire(firstLine)
    if (callout != null) {
        val kind = runCatching { CalloutKind.valueOf(callout.groupValues[1].uppercase()) }.getOrDefault(CalloutKind.NOTE)
        val rest = buildString {
            val first = callout.groupValues[2].trim()
            if (first.isNotEmpty()) append(first)
            val remaining = text.lineSequence().drop(1).joinToString("\n").trim()
            if (remaining.isNotEmpty()) {
                if (isNotEmpty()) append('\n')
                append(remaining)
            }
        }
        return ContentBlock.Callout(kind, rest)
    }
    return ContentBlock.Quote(text)
}

// ---- Tables ---------------------------------------------------------------

/** Splits a Markdown table row on unescaped pipes outside inline code. */
internal fun splitTableRow(line: String): List<String> {
    val cells = ArrayList<String>()
    val current = StringBuilder()
    var inCode = false
    var i = 0
    while (i < line.length) {
        val ch = line[i]
        if (ch == '\\' && i + 1 < line.length && line[i + 1] == '|') {
            current.append('|')
            i += 2
            continue
        }
        if (ch == '`') {
            inCode = !inCode
            current.append(ch)
            i++
            continue
        }
        if (ch == '|' && !inCode) {
            cells += current.toString().trim()
            current.setLength(0)
            i++
            continue
        }
        current.append(ch)
        i++
    }
    cells += current.toString().trim()
    val trimmed = line.trim()
    if (trimmed.startsWith("|") && cells.isNotEmpty() && cells.first().isEmpty()) cells.removeAt(0)
    if (trimmed.endsWith("|") && cells.isNotEmpty() && cells.last().isEmpty()) cells.removeAt(cells.lastIndex)
    return cells
}

/** Returns alignments when [delimiterLine] is a valid GFM delimiter row. */
internal fun parseTableDelimiter(delimiterLine: String, columnCount: Int): List<TableAlignment>? {
    if (columnCount <= 0) return null
    val cells = splitTableRow(delimiterLine)
    if (cells.size != columnCount) return null
    val alignments = ArrayList<TableAlignment>(columnCount)
    for (cell in cells) {
        val value = cell.trim()
        if (!TABLE_DELIMITER_CELL_RE.matches(value)) return null
        val left = value.startsWith(":")
        val right = value.endsWith(":")
        alignments += when {
            left && right -> TableAlignment.CENTER
            right -> TableAlignment.RIGHT
            left -> TableAlignment.LEFT
            else -> TableAlignment.NONE
        }
    }
    return alignments
}

// ---- Inline Markdown ------------------------------------------------------

@Immutable
internal data class InlinePalette(
    val text: Color,
    val link: Color,
    val codeBackground: Color,
    val codeText: Color,
)

private val ESCAPABLE_CHARS = "\\`*_{}[]()#+-.!|~>"

/**
 * Parses inline Markdown into an AnnotatedString: bold, italic, bold+italic,
 * strikethrough, inline code, [links](url), <autolinks> and bare http(s) URLs.
 * Unmatched markers are left as literal text; only http(s)/mailto links are
 * made clickable. Depth is bounded to keep pathological input cheap.
 */
internal fun buildInlineMarkdown(
    text: String,
    palette: InlinePalette,
    baseStyle: SpanStyle = SpanStyle(),
    depth: Int = 0,
    allowLinks: Boolean = true,
): AnnotatedString {
    val builder = AnnotatedString.Builder()
    appendInline(builder, text, palette, baseStyle, depth, allowLinks)
    return builder.toAnnotatedString()
}

private fun appendInline(
    builder: AnnotatedString.Builder,
    text: String,
    palette: InlinePalette,
    style: SpanStyle,
    depth: Int,
    allowLinks: Boolean,
) {
    if (text.isEmpty()) return
    if (depth > 6) {
        builder.withStyle(style) { append(text) }
        return
    }
    val len = text.length
    val plain = StringBuilder()

    fun flush() {
        if (plain.isNotEmpty()) {
            val chunk = plain.toString()
            plain.setLength(0)
            if (style == SpanStyle()) builder.append(chunk) else builder.withStyle(style) { append(chunk) }
        }
    }

    fun appendLink(label: String, url: String) {
        flush()
        val linkSpan = SpanStyle(color = palette.link, textDecoration = TextDecoration.Underline)
        // The label itself must not be linkified again (a bare-URL label would
        // otherwise recursively add the same link annotation once per depth).
        val inner = buildInlineMarkdown(label.ifEmpty { url }, palette, style.merge(linkSpan), depth + 1, allowLinks = false)
        val start = builder.length
        builder.append(inner)
        val end = builder.length
        if (end > start) {
            builder.addLink(LinkAnnotation.Url(url, TextLinkStyles(style = linkSpan)), start, end)
        }
    }

    var i = 0
    while (i < len) {
        val c = text[i]

        // Backslash escape.
        if (c == '\\' && i + 1 < len && text[i + 1] in ESCAPABLE_CHARS) {
            plain.append(text[i + 1])
            i += 2
            continue
        }

        // Inline code span.
        if (c == '`') {
            var tickEnd = i
            while (tickEnd < len && text[tickEnd] == '`') tickEnd++
            val ticks = tickEnd - i
            val fence = "`".repeat(ticks)
            val close = text.indexOf(fence, tickEnd)
            if (close >= 0) {
                flush()
                var code = text.substring(tickEnd, close).replace('\n', ' ')
                if (code.length >= 2 && code.startsWith(" ") && code.endsWith(" ") && code.isNotBlank()) {
                    code = code.substring(1, code.length - 1)
                }
                val codeStyle = style.merge(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = palette.codeBackground,
                        color = palette.codeText,
                    ),
                )
                builder.withStyle(codeStyle) { append(code) }
                i = close + ticks
                continue
            }
            plain.append(fence)
            i = tickEnd
            continue
        }

        // Markdown link or image: [label](url) / ![alt](url). Images are shown
        // as their alt text linked to the URL (no remote image loading).
        if (allowLinks && (c == '[' || (c == '!' && i + 1 < len && text[i + 1] == '['))) {
            val bracket = if (c == '!') i + 1 else i
            val parsed = parseLinkAt(text, bracket)
            if (parsed != null) {
                val label = text.substring(bracket + 1, parsed.labelEnd)
                if (isSafeUrl(parsed.url)) {
                    appendLink(label, parsed.url)
                } else {
                    flush()
                    builder.append(buildInlineMarkdown(label, palette, style, depth + 1, allowLinks = false))
                }
                i = parsed.end
                continue
            }
        }

        // Autolink: <https://example.com> or <mailto:...>.
        if (allowLinks && c == '<') {
            val end = text.indexOf('>', i + 1)
            if (end > i + 1) {
                val inner = text.substring(i + 1, end)
                if (!inner.any { it.isWhitespace() } && isSafeUrl(inner)) {
                    appendLink(inner, inner)
                    i = end + 1
                    continue
                }
            }
        }

        // Bare http(s) URL.
        if (allowLinks && (c == 'h' || c == 'H') &&
            (text.startsWith("http://", i, ignoreCase = true) || text.startsWith("https://", i, ignoreCase = true))
        ) {
            var end = i
            while (end < len && !text[end].isWhitespace() && text[end] !in "<>\"'") end++
            var urlEnd = end
            while (urlEnd > i && text[urlEnd - 1] in ".,;:!?") urlEnd--
            while (urlEnd > i && text[urlEnd - 1] == ')') {
                val candidate = text.substring(i, urlEnd)
                if (candidate.count { it == ')' } <= candidate.count { it == '(' }) break
                urlEnd--
            }
            if (urlEnd > i) {
                val url = text.substring(i, urlEnd)
                if (isSafeUrl(url)) {
                    appendLink(url, url)
                    i = urlEnd
                    continue
                }
            }
        }

        // Emphasis / strong / strikethrough.
        val emphasis = matchEmphasis(text, i)
        if (emphasis != null) {
            val delimiter = emphasis.first
            val contentStart = i + delimiter.length
            val close = findClosingDelimiter(text, delimiter, contentStart)
            if (close > contentStart) {
                flush()
                val inner = text.substring(contentStart, close)
                builder.append(buildInlineMarkdown(inner, palette, style.merge(emphasis.second), depth + 1, allowLinks))
                i = close + delimiter.length
                continue
            }
        }

        plain.append(c)
        i++
    }
    flush()
}

private fun parseLinkAt(text: String, bracketStart: Int): ParsedLink? {
    var closeBracket = -1
    var i = bracketStart + 1
    while (i < text.length) {
        when (text[i]) {
            '\\' -> i += 2
            ']' -> {
                closeBracket = i
                i = text.length
            }
            else -> i++
        }
    }
    if (closeBracket < 0 || closeBracket + 1 >= text.length || text[closeBracket + 1] != '(') return null
    var depth = 1
    var j = closeBracket + 2
    while (j < text.length) {
        when (text[j]) {
            '\\' -> j += 2
            '(' -> {
                depth++
                j++
            }
            ')' -> {
                depth--
                if (depth == 0) {
                    val destination = text.substring(closeBracket + 2, j).trim().substringBefore(' ').trim()
                    if (destination.isEmpty()) return null
                    return ParsedLink(closeBracket, destination, j + 1)
                }
                j++
            }
            else -> j++
        }
    }
    return null
}

private data class ParsedLink(val labelEnd: Int, val url: String, val end: Int)

private fun isSafeUrl(url: String): Boolean {
    if (url.isEmpty() || url.length > 2048 || url.any { it.isWhitespace() }) return false
    val lower = url.lowercase()
    return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")
}

private fun matchEmphasis(text: String, index: Int): Pair<String, SpanStyle>? {
    val c = text[index]
    if (c != '*' && c != '_' && c != '~') return null
    val len = text.length
    if (c == '~') {
        if (index + 1 < len && text[index + 1] == '~' && index + 2 < len && !text[index + 2].isWhitespace()) {
            return "~~" to SpanStyle(textDecoration = TextDecoration.LineThrough)
        }
        return null
    }
    if (c == '_' && index > 0 && text[index - 1].isLetterOrDigit()) return null
    val strong = index + 1 < len && text[index + 1] == c
    val triple = strong && index + 2 < len && text[index + 2] == c
    return when {
        triple -> {
            if (index + 3 >= len || text[index + 3].isWhitespace()) null
            else "$c$c$c" to SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
        }
        strong -> {
            if (index + 2 >= len || text[index + 2].isWhitespace()) null
            else "$c$c" to SpanStyle(fontWeight = FontWeight.Bold)
        }
        else -> {
            if (index + 1 >= len || text[index + 1].isWhitespace()) null
            else c.toString() to SpanStyle(fontStyle = FontStyle.Italic)
        }
    }
}

private fun findClosingDelimiter(text: String, delimiter: String, from: Int): Int {
    var position = from
    while (position < text.length) {
        val index = text.indexOf(delimiter, position)
        if (index < 0) return -1
        if (index == from) return -1 // empty emphasis like "****" is not emphasis
        val closer = delimiter[0]
        val before = text[index - 1]
        val closeEnd = index + delimiter.length
        val after = text.getOrNull(closeEnd)
        val underscoreOk = closer != '_' || after == null || !after.isLetterOrDigit()
        var escaped = false
        var backslashes = 0
        var k = index - 1
        while (k >= from && text[k] == '\\') {
            backslashes++
            k--
        }
        if (backslashes % 2 == 1) escaped = true
        if (!escaped && !before.isWhitespace() && underscoreOk) return index
        position = index + delimiter.length
    }
    return -1
}

// ---- Lightweight code highlighting ----------------------------------------

internal enum class CodeTokenType { PLAIN, KEYWORD, STRING, COMMENT, NUMBER }

internal data class CodeToken(val type: CodeTokenType, val text: String)

private val KEYWORDS_KOTLIN = setOf(
    "fun", "val", "var", "if", "else", "when", "for", "while", "do", "return", "class", "object",
    "interface", "data", "sealed", "enum", "import", "package", "try", "catch", "finally", "throw",
    "null", "true", "false", "is", "as", "in", "out", "by", "suspend", "override", "private", "public",
    "internal", "protected", "companion", "init", "this", "super", "typealias", "where", "lateinit",
    "const", "inline", "crossinline", "noinline", "reified", "operator", "infix", "tailrec", "external",
    "annotation", "abstract", "open", "final", "vararg", "constructor",
)
private val KEYWORDS_CLIKE = setOf(
    "public", "private", "protected", "class", "static", "void", "int", "long", "double", "float",
    "boolean", "char", "byte", "short", "if", "else", "for", "while", "do", "return", "new", "import",
    "package", "extends", "implements", "interface", "try", "catch", "finally", "throw", "throws",
    "switch", "case", "break", "continue", "default", "true", "false", "null", "this", "super", "final",
    "abstract", "synchronized", "volatile", "transient", "native", "enum", "record", "instanceof", "var",
    "struct", "typedef", "sizeof", "const", "unsigned", "signed", "namespace", "template", "auto", "using",
)
private val KEYWORDS_PYTHON = setOf(
    "def", "class", "return", "if", "elif", "else", "for", "while", "in", "not", "and", "or", "is",
    "None", "True", "False", "import", "from", "as", "with", "try", "except", "finally", "raise",
    "lambda", "pass", "break", "continue", "global", "nonlocal", "yield", "async", "await", "assert",
    "del", "match", "case", "self",
)
private val KEYWORDS_JS = setOf(
    "function", "var", "let", "const", "if", "else", "for", "while", "do", "return", "class", "extends",
    "new", "import", "export", "from", "default", "try", "catch", "finally", "throw", "switch", "case",
    "break", "continue", "typeof", "instanceof", "in", "of", "null", "undefined", "true", "false", "this",
    "super", "async", "await", "yield", "static", "get", "set", "void", "delete", "interface", "type",
    "enum", "implements", "public", "private", "protected", "readonly", "as",
)
private val KEYWORDS_GO = setOf(
    "package", "import", "func", "var", "const", "type", "struct", "interface", "if", "else", "for",
    "range", "return", "go", "defer", "chan", "select", "switch", "case", "default", "break", "continue",
    "fallthrough", "map", "nil", "true", "false", "make", "new", "len", "cap", "append", "string", "int",
    "int64", "float64", "bool", "byte", "rune", "error",
)
private val KEYWORDS_RUST = setOf(
    "fn", "let", "mut", "if", "else", "match", "for", "while", "loop", "return", "struct", "enum", "impl",
    "trait", "use", "mod", "pub", "crate", "self", "Self", "super", "where", "async", "await", "move",
    "ref", "const", "static", "type", "unsafe", "extern", "as", "in", "true", "false", "Some", "None",
    "Ok", "Err",
)
private val KEYWORDS_BASH = setOf(
    "if", "then", "else", "elif", "fi", "for", "while", "until", "do", "done", "case", "esac", "function",
    "in", "select", "time", "coproc", "return", "exit", "export", "local", "readonly", "declare", "typeset",
    "unset", "shift", "source", "alias", "unalias", "echo", "cd", "pwd", "set", "trap", "test", "true",
    "false",
)
private val KEYWORDS_SQL = setOf(
    "select", "from", "where", "insert", "into", "values", "update", "set", "delete", "create", "table",
    "alter", "drop", "index", "join", "inner", "left", "right", "outer", "on", "group", "by", "order",
    "having", "limit", "offset", "union", "all", "as", "distinct", "and", "or", "not", "null", "is", "in",
    "like", "between", "case", "when", "then", "else", "end", "primary", "key", "foreign", "references",
    "default", "unique",
)

/**
 * Lightweight tokenizer for fenced code. Unknown languages return one PLAIN
 * token. It favours small, predictable work over full grammar accuracy.
 */
internal fun highlightCode(code: String, language: String): List<CodeToken> {
    val lang = language.trim().lowercase().substringBefore(' ')
    if (code.isEmpty()) return emptyList()
    val kind = when (lang) {
        "kt", "kotlin", "kts" -> Lang.KOTLIN
        "json", "jsonc" -> Lang.JSON
        "py", "python", "py3" -> Lang.PYTHON
        "js", "javascript", "jsx", "ts", "typescript", "tsx" -> Lang.JS
        "sh", "bash", "shell", "zsh", "console", "shellscript" -> Lang.BASH
        "go", "golang" -> Lang.GO
        "rs", "rust" -> Lang.RUST
        "sql" -> Lang.SQL
        "java", "c", "h", "cpp", "c++", "cc", "hpp", "cxx", "cs", "csharp", "swift", "php", "scala", "dart" -> Lang.CLIKE
        else -> return listOf(CodeToken(CodeTokenType.PLAIN, code))
    }
    val tokens = ArrayList<CodeToken>()
    fun add(type: CodeTokenType, text: String) {
        if (text.isEmpty()) return
        val last = tokens.lastOrNull()
        if (last != null && last.type == type) tokens[tokens.lastIndex] = CodeToken(type, last.text + text)
        else tokens += CodeToken(type, text)
    }
    if (kind == Lang.JSON) {
        highlightJson(code, ::add)
        return tokens
    }
    val keywords = when (kind) {
        Lang.KOTLIN -> KEYWORDS_KOTLIN
        Lang.PYTHON -> KEYWORDS_PYTHON
        Lang.JS -> KEYWORDS_JS
        Lang.BASH -> KEYWORDS_BASH
        Lang.GO -> KEYWORDS_GO
        Lang.RUST -> KEYWORDS_RUST
        Lang.SQL -> KEYWORDS_SQL
        else -> KEYWORDS_CLIKE
    }
    val hashComments = kind == Lang.PYTHON || kind == Lang.BASH
    val slashComments = !hashComments
    val tripleQuotes = kind == Lang.PYTHON || kind == Lang.KOTLIN
    val backtickStrings = kind == Lang.JS
    val len = code.length
    var i = 0
    while (i < len) {
        val c = code[i]
        // Comments.
        if (hashComments && c == '#') {
            var end = code.indexOf('\n', i).let { if (it < 0) len else it }
            add(CodeTokenType.COMMENT, code.substring(i, end))
            i = end
            continue
        }
        if (slashComments && c == '/' && i + 1 < len) {
            val next = code[i + 1]
            if (next == '/') {
                val end = code.indexOf('\n', i).let { if (it < 0) len else it }
                add(CodeTokenType.COMMENT, code.substring(i, end))
                i = end
                continue
            }
            if (next == '*' && kind != Lang.SQL) {
                val close = code.indexOf("*/", i + 2)
                val end = if (close < 0) len else close + 2
                add(CodeTokenType.COMMENT, code.substring(i, end))
                i = end
                continue
            }
        }
        if (kind == Lang.SQL && c == '-' && i + 1 < len && code[i + 1] == '-') {
            val end = code.indexOf('\n', i).let { if (it < 0) len else it }
            add(CodeTokenType.COMMENT, code.substring(i, end))
            i = end
            continue
        }
        // Strings.
        if (tripleQuotes && (code.startsWith("\"\"\"", i) || code.startsWith("'''", i))) {
            val delim = code.substring(i, i + 3)
            val close = code.indexOf(delim, i + 3)
            val end = if (close < 0) len else close + 3
            add(CodeTokenType.STRING, code.substring(i, end))
            i = end
            continue
        }
        if (c == '"' || c == '\'' || (backtickStrings && c == '`')) {
            val quote = c
            var j = i + 1
            while (j < len) {
                val ch = code[j]
                if (ch == '\\' && quote != '`') {
                    j += 2
                    continue
                }
                if (ch == quote) {
                    j++
                    break
                }
                if (ch == '\n' && quote != '`') {
                    break
                }
                j++
            }
            add(CodeTokenType.STRING, code.substring(i, minOf(j, len)))
            i = minOf(j, len)
            continue
        }
        // Numbers.
        if (c.isDigit()) {
            var j = i + 1
            while (j < len && (code[j].isLetterOrDigit() || code[j] == '_' || code[j] == '.')) j++
            add(CodeTokenType.NUMBER, code.substring(i, j))
            i = j
            continue
        }
        // Identifiers / keywords.
        if (c.isLetter() || c == '_' || (c == '$' && kind == Lang.BASH)) {
            var j = i + 1
            while (j < len && (code[j].isLetterOrDigit() || code[j] == '_' || (code[j] == '$' && kind == Lang.BASH))) j++
            val word = code.substring(i, j)
            val isKeyword = if (kind == Lang.SQL) keywords.contains(word.lowercase()) else keywords.contains(word)
            add(if (isKeyword) CodeTokenType.KEYWORD else CodeTokenType.PLAIN, word)
            i = j
            continue
        }
        // Everything else is plain text; accumulate the rest of a run.
        var j = i + 1
        while (j < len) {
            val ch = code[j]
            if (ch.isLetterOrDigit() || ch == '_' || ch == '"' || ch == '\'' || (backtickStrings && ch == '`')) break
            if (hashComments && ch == '#') break
            if (slashComments && ch == '/' && j + 1 < len && (code[j + 1] == '/' || code[j + 1] == '*')) break
            j++
        }
        add(CodeTokenType.PLAIN, code.substring(i, j))
        i = j
    }
    return tokens
}

private enum class Lang { KOTLIN, JSON, PYTHON, JS, BASH, GO, RUST, SQL, CLIKE }

private fun highlightJson(code: String, add: (CodeTokenType, String) -> Unit) {
    val len = code.length
    var i = 0
    while (i < len) {
        val c = code[i]
        if (c == '"') {
            var j = i + 1
            while (j < len) {
                if (code[j] == '\\') {
                    j += 2
                    continue
                }
                if (code[j] == '"') {
                    j++
                    break
                }
                j++
            }
            var k = j
            while (k < len && code[k].isWhitespace()) k++
            val isKey = k < len && code[k] == ':'
            add(if (isKey) CodeTokenType.KEYWORD else CodeTokenType.STRING, code.substring(i, minOf(j, len)))
            i = minOf(j, len)
            continue
        }
        if (c.isDigit() || (c == '-' && i + 1 < len && code[i + 1].isDigit())) {
            var j = i + 1
            while (j < len && (code[j].isDigit() || code[j] in ".eE+-")) j++
            add(CodeTokenType.NUMBER, code.substring(i, j))
            i = j
            continue
        }
        if (c.isLetter()) {
            var j = i + 1
            while (j < len && code[j].isLetter()) j++
            val word = code.substring(i, j)
            add(if (word == "true" || word == "false" || word == "null") CodeTokenType.KEYWORD else CodeTokenType.PLAIN, word)
            i = j
            continue
        }
        var j = i + 1
        while (j < len && !(code[j].isLetterOrDigit() || code[j] == '"' || code[j] == '-')) j++
        add(CodeTokenType.PLAIN, code.substring(i, j))
        i = j
    }
}
