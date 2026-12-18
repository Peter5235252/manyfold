package io.github.peter5235252.manyfold.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentBlocksTest {

    @Test
    fun `splits prose and closed fenced code blocks`() {
        val blocks = parseContentBlocks(
            "Before\n\n```kotlin\nfun main() {\n    println(\"hi\")\n}\n```\n\nAfter",
        )
        assertEquals(3, blocks.size)
        assertEquals(ContentBlock.Prose("Before"), blocks[0])
        assertEquals(ContentBlock.Code("kotlin", "fun main() {\n    println(\"hi\")\n}\n"), blocks[1])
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
        assertEquals(ContentBlock.Code("desktop-exec", "uname -sm\n"), blocks[1])
    }
}
