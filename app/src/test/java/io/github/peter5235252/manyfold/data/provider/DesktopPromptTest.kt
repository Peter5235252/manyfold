package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.Role
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPromptTest {

    private val client = OkHttpClient()
    private val messages = listOf(
        ChatMessage(id = "1", role = Role.USER, content = "What kernel is my PC running?"),
        ChatMessage(id = "2", role = Role.TOOL, content = "Linux x86_64", toolName = "desktop-exec", exitCode = 0),
    )
    private val prompt = "Desktop tool prompt"

    @Test
    fun `openai sends instructions and maps tool results to a user input`() {
        val body = OpenAiProvider(client).buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gpt-6.3-astra"), messages, apiKey = "test", systemPrompt = prompt),
        )
        assertEquals(prompt, body.getString("instructions"))
        val input = body.getJSONArray("input")
        assertEquals("user", input.getJSONObject(1).getString("role"))
        val content = input.getJSONObject(1).getString("content")
        assertTrue(content.contains("desktop-exec"))
        assertTrue(content.contains("exit code 0"))
        assertTrue(content.contains("Linux x86_64"))
    }

    @Test
    fun `anthropic sends a system field and a user tool message`() {
        val body = AnthropicProvider(client).buildRequestBody(
            ProviderRequest(ModelCatalog.byId("claude-opus-5-5"), messages, apiKey = "test", systemPrompt = prompt),
        )
        assertEquals(prompt, body.getString("system"))
        val mapped = body.getJSONArray("messages")
        assertEquals("user", mapped.getJSONObject(1).getString("role"))
        assertTrue(mapped.getJSONObject(1).getString("content").contains("Result of `desktop-exec`"))
    }

    @Test
    fun `gemini sends systemInstruction and maps a tool result to the user role`() {
        val body = GeminiProvider(client).buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gemini-4-carbon"), messages, apiKey = "test", systemPrompt = prompt),
        )
        val systemText = body.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text")
        assertEquals(prompt, systemText)
        val contents = body.getJSONArray("contents")
        assertEquals("user", contents.getJSONObject(1).getString("role"))
    }

    @Test
    fun `openai compatible prepends the system message`() {
        val body = OpenAiCompatibleProvider(client, deepSeek = false).buildRequestBody(
            "local-model",
            messages,
            includeUsage = false,
            systemPrompt = prompt,
        )
        val mapped = body.getJSONArray("messages")
        assertEquals(3, mapped.length())
        assertEquals("system", mapped.getJSONObject(0).getString("role"))
        assertEquals(prompt, mapped.getJSONObject(0).getString("content"))
        assertEquals("user", mapped.getJSONObject(2).getString("role"))
        assertTrue(mapped.getJSONObject(2).getString("content").contains("Linux x86_64"))
    }
}
