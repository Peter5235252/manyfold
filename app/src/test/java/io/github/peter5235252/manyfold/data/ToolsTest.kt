package io.github.peter5235252.manyfold.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class ToolsTest {

    @Test
    fun `github tools are gated on connection and toggle`() {
        val tools = BuiltInTools()
        val withGithub = tools.specs(githubConnected = true, githubToolsEnabled = true).map { it.name }
        assertTrue("github_read_file" in withGithub)
        assertTrue("github_get_pull_diff" in withGithub)
        assertTrue("fetch_url" in withGithub)

        val noGithub = tools.specs(githubConnected = false, githubToolsEnabled = true).map { it.name }
        assertFalse("github_read_file" in noGithub)
        assertTrue("fetch_url" in noGithub)

        val off = tools.specs(githubConnected = true, githubToolsEnabled = false).map { it.name }
        assertFalse("github_read_file" in off)
        assertTrue("fetch_url" in off)

        val desktop = tools.specs(githubConnected = false, githubToolsEnabled = false, desktopEnabled = true)
        val desktopTool = desktop.first { it.name == "desktop_exec" }
        assertEquals(ToolRisk.WRITE, desktopTool.risk)
        assertTrue(desktopTool.description.contains("Never use fetch_url"))
    }

    @Test
    fun `sanitize tool history drops dangling calls and orphan results`() {
        val dangling = listOf(
            ChatMessage("1", Role.USER, "hi"),
            ChatMessage(
                "2",
                Role.ASSISTANT,
                "",
                toolCalls = listOf(ToolCall("c1", "fetch_url", "{}")),
            ),
            ChatMessage("3", Role.USER, "next"),
        )
        assertEquals(listOf("1", "3"), sanitizeToolHistory(dangling).map { it.id })

        val valid = listOf(
            ChatMessage("1", Role.USER, "hi"),
            ChatMessage(
                "2",
                Role.ASSISTANT,
                "",
                toolCalls = listOf(ToolCall("c1", "fetch_url", "{}")),
            ),
            ChatMessage("3", Role.TOOL, "result", toolCallId = "c1", toolName = "fetch_url"),
            ChatMessage("4", Role.USER, "next"),
        )
        assertEquals(listOf("1", "2", "3", "4"), sanitizeToolHistory(valid).map { it.id })

        val orphan = listOf(ChatMessage("1", Role.TOOL, "loose", toolCallId = "gone"), ChatMessage("2", Role.USER, "hi"))
        assertEquals(listOf("2"), sanitizeToolHistory(orphan).map { it.id })
    }

    @Test
    fun `built-in tools return clean errors for missing args and missing github auth`() {
        val tools = BuiltInTools()
        val missingArg = tools.execute(ToolCall("1", "github_search_repos", "{}"), githubToken = "token")
        assertTrue(missingArg.isError)
        assertTrue(missingArg.content.contains("Missing required argument"))

        val noAuth = tools.execute(ToolCall("2", "github_list_issues", """{"repo":"a/b"}"""), githubToken = null)
        assertTrue(noAuth.isError)
        assertTrue(noAuth.content.contains("GitHub is not connected"))

        val unknown = tools.execute(ToolCall("3", "not_a_tool", "{}"), githubToken = null)
        assertTrue(unknown.isError)
        assertTrue(unknown.content.contains("Unknown tool"))
    }

    @Test
    fun `web fetch blocks private loopback and non-http urls`() {
        assertNotNull(WebFetch.validatePublicUrl(URI("http://127.0.0.1/secret")))
        assertNotNull(WebFetch.validatePublicUrl(URI("http://localhost/")))
        assertNotNull(WebFetch.validatePublicUrl(URI("http://192.168.1.10/")))
        assertNotNull(WebFetch.validatePublicUrl(URI("http://10.0.0.5/")))
        assertNotNull(WebFetch.validatePublicUrl(URI("http://[::1]/")))
        assertNotNull(WebFetch.validatePublicUrl(URI("file:///etc/passwd")))
        assertNotNull(WebFetch.validatePublicUrl(URI("http://100.64.0.1/")))
        assertNull(WebFetch.validatePublicUrl(URI("http://93.184.216.34/")))
    }

    @Test
    fun `html fetch strips scripts and extracts readable text`() {
        val text = WebFetch.htmlToText(
            """<html><head><title>Release notes</title><style>body{color:red}</style></head>
               <body><script>alert('x')</script><h1>Manyfold 0.3</h1><p>New &amp; improved tools.</p><ul><li>GitHub</li><li>Files</li></ul></body></html>""",
        )
        assertTrue(text.startsWith("# Release notes"))
        assertTrue(text.contains("Manyfold 0.3"))
        assertTrue(text.contains("New & improved tools."))
        assertTrue(text.contains("- GitHub"))
        assertFalse(text.contains("alert"))
        assertFalse(text.contains("color:red"))
        assertFalse(text.contains("<h1>"))
    }

    @Test
    fun `client web search tool is gated and parses deepseek search results`() {
        val tools = BuiltInTools()
        assertTrue(tools.specs(githubConnected = false, githubToolsEnabled = false, clientWebSearchEnabled = true)
            .any { it.name == "web_search" })
        assertFalse(tools.specs(githubConnected = false, githubToolsEnabled = false)
            .any { it.name == "web_search" })
        val parsed = DeepSeekSearch.parseResults(
            """{"results":[{"title":"Fresh news","url":"https://example.com/news","snippet":"Short","summary":"Long summary"},{"title":"Bad","url":"javascript:alert(1)"}]}""",
        )
        assertEquals(1, parsed.size)
        assertEquals("Fresh news", parsed[0].title)
        assertEquals("https://example.com/news", parsed[0].url)
        assertEquals("Long summary", parsed[0].summary)
    }

    @Test
    fun `tool arguments parse safely`() {
        assertEquals("manyfold", parseToolArguments("""{"query":"manyfold"}""").getString("query"))
        assertEquals(0, parseToolArguments("not json").length())
        assertEquals(0, parseToolArguments("").length())
        val spec = ToolSpec("x", "desc", JSONObject().put("type", "object"))
        assertEquals("function", spec.toOpenAiFunction().getString("type"))
        assertEquals("x", spec.toAnthropicTool().getString("name"))
    }
}
