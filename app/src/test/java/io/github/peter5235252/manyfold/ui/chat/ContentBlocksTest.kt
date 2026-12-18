package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentBlocksTest {

    private val palette = InlinePalette(
        text = Color.Black,
        link = Color.Blue,
        codeBackground = Color.LightGray,
        codeText = Color.Black,
    )

    @Test
    fun `splits prose and closed fenced code blocks`() {
        val blocks = parseContentBlocks(
            "Before\n\n```kotlin\nfun main() {\n    println(\"hi\")\n}\n```\n\nAfter",
        )
        assertEquals(3, blocks.size)
        assertEquals(ContentBlock.Prose("Before"), blocks[0])
        assertEquals(ContentBlock.Code("kotlin", "fun main() {\n    println(\"hi\")\n}"), blocks[1])
        assertEquals(ContentBlock.Prose("After"), blocks[2])
    }

    @Test
    fun `unclosed fence streams as a code block`() {
        val blocks = parseContentBlocks("Text\n```python\nprint(1)")
        assertEquals(2, blocks.size)
        assertEquals(ContentBlock.Prose("Text"), blocks[0])
        assertEquals(ContentBlock.Code("python", "print(1)"), blocks[1])
    }

    @Test
    fun `plain text is a single prose block`() {
        val blocks = parseContentBlocks("Just a plain answer.")
        assertEquals(listOf(ContentBlock.Prose("Just a plain answer.")), blocks)
    }

    @Test
    fun `empty or whitespace input produces no blocks`() {
        assertTrue(parseContentBlocks("").isEmpty())
        assertTrue(parseContentBlocks("   \n\n ").isEmpty())
    }

    @Test
    fun `desktop-exec fence is exposed as a tagged code block`() {
        val blocks = parseContentBlocks("Checking now.\n\n```desktop-exec\nuname -sm\n```\n")
        assertEquals(2, blocks.size)
        assertEquals(ContentBlock.Prose("Checking now."), blocks[0])
        assertEquals(ContentBlock.Code("desktop-exec", "uname -sm"), blocks[1])
        assertTrue((blocks[1] as ContentBlock.Code).isDesktopExec())
        assertTrue(ContentBlock.Code("desktop_exec", "uname -sm").isDesktopExec())
        assertTrue(ContentBlock.Code("desktop-exec-command", "uname -sm").isDesktopExec())
        assertFalse(ContentBlock.Code("kotlin", "x").isDesktopExec())
    }

    @Test
    fun `parses ATX and setext headings`() {
        val blocks = parseContentBlocks("# Title\n\n### Details ###\n\nSub\n---\n\nAnother\n===")
        assertEquals(
            listOf(
                ContentBlock.Heading(1, "Title"),
                ContentBlock.Heading(3, "Details"),
                ContentBlock.Heading(2, "Sub"),
                ContentBlock.Heading(1, "Another"),
            ),
            blocks,
        )
    }

    @Test
    fun `thematic break between paragraphs is a divider`() {
        val blocks = parseContentBlocks("Above\n\n---\n\nBelow")
        assertEquals(
            listOf(ContentBlock.Prose("Above"), ContentBlock.Divider, ContentBlock.Prose("Below")),
            blocks,
        )
    }

    @Test
    fun `parses GFM table with alignments escaped pipes and code pipes`() {
        val blocks = parseContentBlocks(
            "| Name | Value | Note |\n" +
                "|:---|---:|:---:|\n" +
                "| a | 1 | x \\| y |\n" +
                "| `a|b` | 2 | ok |\n",
        )
        assertEquals(1, blocks.size)
        val table = blocks[0] as ContentBlock.Table
        assertEquals(listOf("Name", "Value", "Note"), table.headers)
        assertEquals(
            listOf(TableAlignment.LEFT, TableAlignment.RIGHT, TableAlignment.CENTER),
            table.alignments,
        )
        assertEquals(
            listOf(
                listOf("a", "1", "x | y"),
                listOf("`a|b`", "2", "ok"),
            ),
            table.rows,
        )
    }

    @Test
    fun `pipe text without a delimiter row stays prose`() {
        val blocks = parseContentBlocks("a | b\nnot a delimiter")
        assertEquals(listOf(ContentBlock.Prose("a | b\nnot a delimiter")), blocks)
    }

    @Test
    fun `parses nested unordered tasks with checked states`() {
        val blocks = parseContentBlocks("- one\n  - two\n- [x] done\n- [ ] todo")
        val list = blocks.single() as ContentBlock.ListBlock
        assertFalse(list.ordered)
        assertEquals(
            listOf(
                ListItem("one", 0, null),
                ListItem("two", 1, null),
                ListItem("done", 0, true),
                ListItem("todo", 0, false),
            ),
            list.items,
        )
        assertEquals(listOf("•", "◦", "•", "•"), listMarkers(list))
    }

    @Test
    fun `ordered lists keep their start and number nested items`() {
        val blocks = parseContentBlocks("3. three\n4. four\n  1. nested\n5. five")
        val list = blocks.single() as ContentBlock.ListBlock
        assertTrue(list.ordered)
        assertEquals(3, list.start)
        assertEquals(listOf("3.", "4.", "1.", "5."), listMarkers(list))
    }

    @Test
    fun `parses blockquotes and GitHub callouts`() {
        val blocks = parseContentBlocks(
            "> Just a quote\n> second line\n\n" +
                "> [!WARNING]\n> **Be careful** with this\n\n" +
                "> [!tip] Fast tip",
        )
        assertEquals(3, blocks.size)
        assertEquals(ContentBlock.Quote("Just a quote\nsecond line"), blocks[0])
        assertEquals(ContentBlock.Callout(CalloutKind.WARNING, "**Be careful** with this"), blocks[1])
        assertEquals(ContentBlock.Callout(CalloutKind.TIP, "Fast tip"), blocks[2])
    }

    @Test
    fun `inline markdown renders text and styles`() {
        val result = buildInlineMarkdown(
            "**bold** and *italic* and ~~gone~~ and `code` and [site](https://example.com)",
            palette,
        )
        assertEquals("bold and italic and gone and code and site", result.text)
        val spans = result.spanStyles.map { it.item }
        assertTrue(spans.any { it.fontWeight == FontWeight.Bold })
        assertTrue(spans.any { it.fontStyle == FontStyle.Italic })
        assertTrue(spans.any { it.textDecoration == TextDecoration.LineThrough })
        assertTrue(spans.any { it.fontFamily == FontFamily.Monospace && it.background == Color.LightGray })
        val links = result.getLinkAnnotations(0, result.length)
        assertTrue(links.any { (it.item as? LinkAnnotation.Url)?.url == "https://example.com" })
    }

    @Test
    fun `inline markdown handles autolinks bare urls and escapes safely`() {
        val auto = buildInlineMarkdown("Go to <https://example.com/a>.", palette)
        assertEquals("Go to https://example.com/a.", auto.text)
        assertEquals(
            "https://example.com/a",
            (auto.getLinkAnnotations(0, auto.length).first().item as LinkAnnotation.Url).url,
        )

        val bare = buildInlineMarkdown("See https://example.com/x, ok?", palette)
        assertEquals("See https://example.com/x, ok?", bare.text)
        val bareLinks = bare.getLinkAnnotations(0, bare.length)
        assertEquals(1, bareLinks.size)
        val bareLink = bareLinks.single().item as LinkAnnotation.Url
        assertEquals("https://example.com/x", bareLink.url)

        val unsafe = buildInlineMarkdown("[click](javascript:alert(1))", palette)
        assertEquals("click", unsafe.text)
        assertTrue(unsafe.getLinkAnnotations(0, unsafe.length).isEmpty())

        val escaped = buildInlineMarkdown("\\*not italic\\* and 2 * 3 = 6", palette)
        assertEquals("*not italic* and 2 * 3 = 6", escaped.text)
        assertTrue(escaped.spanStyles.none { it.item.fontStyle == FontStyle.Italic })

        val snake = buildInlineMarkdown("snake_case_name stays", palette)
        assertEquals("snake_case_name stays", snake.text)
        assertTrue(snake.spanStyles.isEmpty())
    }

    @Test
    fun `inline markdown handles bold italic nesting`() {
        val result = buildInlineMarkdown("***both*** and **bold with `code`**", palette)
        assertEquals("both and bold with code", result.text)
        val spans = result.spanStyles.map { it.item }
        assertTrue(spans.any { it.fontWeight == FontWeight.Bold && it.fontStyle == FontStyle.Italic })
        assertTrue(spans.any { it.fontFamily == FontFamily.Monospace })
    }

    @Test
    fun `table column widths fill narrow tables and overflow wide ones`() {
        val narrow = ContentBlock.Table(
            headers = listOf("A", "B"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.LEFT),
            rows = listOf(listOf("1", "2")),
        )
        val narrowWidths = computeColumnWidths(narrow, 332.dp)
        assertEquals(2, narrowWidths.size)
        assertEquals(332f, narrowWidths.fold(0.dp) { acc, width -> acc + width }.value, 1f)

        val wide = ContentBlock.Table(
            headers = listOf("One", "Two", "Three", "Four", "Five", "Six"),
            alignments = List(6) { TableAlignment.LEFT },
            rows = listOf(listOf("a long cell value here", "b", "c", "d", "e", "f")),
        )
        val wideWidths = computeColumnWidths(wide, 332.dp)
        assertTrue(wideWidths.fold(0.dp) { acc, width -> acc + width }.value > 332f)
        assertTrue(wideWidths.all { it.value >= 72f })
    }

    @Test
    fun `code highlighter tokenizes kotlin python and json`() {
        val kotlin = highlightCode("fun main() {\n    println(\"hi\") // greet\n}", "kotlin")
        assertTrue(kotlin.any { it.type == CodeTokenType.KEYWORD && it.text == "fun" })
        assertTrue(kotlin.any { it.type == CodeTokenType.STRING && it.text == "\"hi\"" })
        assertTrue(kotlin.any { it.type == CodeTokenType.COMMENT && it.text == "// greet" })

        val python = highlightCode("def f(x):\n    return '#not comment'  # real\n", "python")
        assertTrue(python.any { it.type == CodeTokenType.KEYWORD && it.text == "def" })
        assertTrue(python.any { it.type == CodeTokenType.STRING && it.text == "'#not comment'" })
        assertTrue(python.any { it.type == CodeTokenType.COMMENT && it.text == "# real" })

        val json = highlightCode("{\"name\": \"value\", \"n\": 3, \"ok\": true}", "json")
        assertTrue(json.any { it.type == CodeTokenType.KEYWORD && it.text == "\"name\"" })
        assertTrue(json.any { it.type == CodeTokenType.STRING && it.text == "\"value\"" })
        assertTrue(json.any { it.type == CodeTokenType.NUMBER && it.text == "3" })
        assertTrue(json.any { it.type == CodeTokenType.KEYWORD && it.text == "true" })

        val unknown = highlightCode("plain text", "unknownlang")
        assertEquals(listOf(CodeToken(CodeTokenType.PLAIN, "plain text")), unknown)
    }
}
