package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.Role
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReasoningEffortProtocolTest {

    private val client = OkHttpClient()
    private val messages = listOf(ChatMessage("1", Role.USER, "Think"))

    @Test
    fun `catalog lists documented reasoning efforts per model`() {
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), ModelCatalog.byId("gpt-6.3-astra").reasoningEfforts)
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), ModelCatalog.byId("gpt-6.2-sol").reasoningEfforts)
        assertEquals(listOf("none", "low", "medium", "high", "xhigh", "max"), ModelCatalog.byId("gpt-6.1-terra").reasoningEfforts)
        assertEquals(listOf("none", "low", "medium", "high", "xhigh", "max"), ModelCatalog.byId("gpt-6-luna").reasoningEfforts)
        for (claude in listOf("claude-fable-5-2", "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5")) {
            assertEquals(listOf("low", "medium", "high", "xhigh", "max"), ModelCatalog.byId(claude).reasoningEfforts)
        }
        assertEquals(listOf("low", "medium", "high"), ModelCatalog.byId("gemini-4-carbon").reasoningEfforts)
        assertEquals(listOf("low", "medium", "high", "xhigh"), ModelCatalog.byId("gemini-4-neon").reasoningEfforts)
        assertEquals(listOf("low", "medium", "high", "xhigh"), ModelCatalog.byId("gemini-4-hydrogen").reasoningEfforts)
        for (deepseek in listOf("deepseek-flash", "deepseek-v4-pro")) {
            assertEquals(listOf("none", "low", "high", "max"), ModelCatalog.byId(deepseek).reasoningEfforts)
        }
        assertTrue(ModelCatalog.byId("local-openai-compatible").reasoningEfforts.isEmpty())
        assertTrue(ModelCatalog.byId("demo-stream").reasoningEfforts.isEmpty())
    }

    @Test
    fun `openai maps reasoning effort and omits when default`() {
        val provider = OpenAiProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(
                ModelCatalog.byId("gpt-6.3-astra"),
                messages,
                apiKey = "test",
                reasoningEffort = "xhigh",
            ),
        )
        assertEquals("xhigh", body.getJSONObject("reasoning").getString("effort"))
        val defaultBody = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gpt-6.3-astra"), messages, apiKey = "test"),
        )
        assertFalse(defaultBody.has("reasoning"))
    }

    @Test
    fun `anthropic maps output_config effort and omits when default`() {
        val provider = AnthropicProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(
                ModelCatalog.byId("claude-opus-5-5"),
                messages,
                apiKey = "test",
                reasoningEffort = "max",
            ),
        )
        assertEquals("max", body.getJSONObject("output_config").getString("effort"))
        val defaultBody = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("claude-opus-5-5"), messages, apiKey = "test"),
        )
        assertFalse(defaultBody.has("output_config"))
    }

    @Test
    fun `gemini maps thinkingLevel and omits when default`() {
        val provider = GeminiProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(
                ModelCatalog.byId("gemini-4-hydrogen"),
                messages,
                apiKey = "test",
                reasoningEffort = "xhigh",
            ),
        )
        val thinking = body.getJSONObject("generationConfig").getJSONObject("thinkingConfig")
        assertEquals("xhigh", thinking.getString("thinkingLevel"))
        val defaultBody = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gemini-4-hydrogen"), messages, apiKey = "test"),
        )
        assertFalse(defaultBody.getJSONObject("generationConfig").has("thinkingConfig"))
    }

    @Test
    fun `deepseek maps reasoning_effort and local servers ignore it`() {
        val deepSeek = OpenAiCompatibleProvider(client, deepSeek = true)
        val body = deepSeek.buildRequestBody(
            modelName = "deepseek-flash",
            messages = messages,
            reasoningEffort = "low",
        )
        assertEquals("low", body.getString("reasoning_effort"))
        val none = deepSeek.buildRequestBody(
            modelName = "deepseek-flash",
            messages = messages,
            reasoningEffort = "none",
        )
        assertEquals("none", none.getString("reasoning_effort"))
    }
}
