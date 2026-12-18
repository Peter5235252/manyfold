package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.Role
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderParsingTest {

    private val client = OkHttpClient()
    private val conversation = listOf(
        ChatMessage(id = "1", role = Role.USER, content = "Hello"),
        ChatMessage(id = "2", role = Role.ASSISTANT, content = "Hi there", modelId = "gpt-6.3-astra"),
        ChatMessage(id = "3", role = Role.USER, content = "How are you?"),
    )

    @Test
    fun `openai responses request keeps conversation local and streams`() {
        val provider = OpenAiProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gpt-6.3-astra"), conversation, apiKey = "test"),
        )
        assertEquals("gpt-6.3-astra", body.getString("model"))
        assertFalse(body.getBoolean("store"))
        assertTrue(body.getBoolean("stream"))
        val input = body.getJSONArray("input")
        assertEquals(3, input.length())
        assertEquals("user", input.getJSONObject(0).getString("role"))
        assertEquals("assistant", input.getJSONObject(1).getString("role"))
        assertEquals("Hi there", input.getJSONObject(1).getString("content"))
    }

    @Test
    fun `openai responses stream events are normalized`() {
        val provider = OpenAiProvider(client)
        assertEquals(
            listOf(ProviderEvent.TextDelta("Hello")),
            provider.parseFrame(SseFrame("response.output_text.delta", """{"type":"response.output_text.delta","delta":"Hello"}""")),
        )
        assertEquals(
            listOf(ProviderEvent.ReasoningDelta("plan")),
            provider.parseFrame(SseFrame(null, """{"type":"response.reasoning_summary_text.delta","delta":"plan"}""")),
        )
        assertEquals(
            listOf(ProviderEvent.Done),
            provider.parseFrame(SseFrame(null, """{"type":"response.completed"}""")),
        )
        assertThrows(ProviderException::class.java) {
            provider.parseFrame(SseFrame("error", """{"type":"response.failed","response":{"error":{"message":"quota exceeded"}}}"""))
        }
    }

    @Test
    fun `anthropic request and text thinking deltas`() {
        val provider = AnthropicProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("claude-opus-5-5"), conversation, apiKey = "test"),
        )
        assertEquals("claude-opus-5-5", body.getString("model"))
        assertEquals(4096, body.getInt("max_tokens"))
        assertTrue(body.getBoolean("stream"))
        assertEquals("assistant", body.getJSONArray("messages").getJSONObject(1).getString("role"))
        assertEquals(
            listOf(ProviderEvent.TextDelta("Hello")),
            provider.parseFrame(SseFrame(null, """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Hello"}}""")),
        )
        assertEquals(
            listOf(ProviderEvent.ReasoningDelta("hmm")),
            provider.parseFrame(SseFrame(null, """{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"hmm"}}""")),
        )
        assertEquals(
            listOf(ProviderEvent.Done),
            provider.parseFrame(SseFrame(null, """{"type":"message_stop"}""")),
        )
        assertThrows(ProviderException::class.java) {
            provider.parseFrame(SseFrame("error", """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""))
        }
    }

    @Test
    fun `gemini request uses model roles and parses thought parts`() {
        val provider = GeminiProvider(client)
        val body = provider.buildRequestBody(
            ProviderRequest(ModelCatalog.byId("gemini-4-carbon"), conversation, apiKey = "test"),
        )
        val contents = body.getJSONArray("contents")
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals("model", contents.getJSONObject(1).getString("role"))
        assertEquals(4096, body.getJSONObject("generationConfig").getInt("maxOutputTokens"))

        val frame = SseFrame(
            null,
            """{"candidates":[{"content":{"parts":[{"text":"plan","thought":true},{"text":"Hello"}]}}]}""",
        )
        assertEquals(
            listOf(ProviderEvent.ReasoningDelta("plan"), ProviderEvent.TextDelta("Hello")),
            provider.parseFrame(frame),
        )
        assertThrows(ProviderException::class.java) {
            provider.parseFrame(SseFrame(null, """{"error":{"code":400,"message":"API key not valid"}}"""))
        }
    }

    @Test
    fun `openai compatible parses content and reasoning deltas`() {
        val provider = OpenAiCompatibleProvider(client, deepSeek = true)
        val body = provider.buildRequestBody("deepseek-flash", conversation, includeUsage = true)
        assertEquals("deepseek-flash", body.getString("model"))
        assertTrue(body.getBoolean("stream"))
        assertTrue(body.getJSONObject("stream_options").getBoolean("include_usage"))

        val frame = SseFrame(
            null,
            JSONObject()
                .put(
                    "choices",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "delta",
                            JSONObject().put("reasoning_content", "think").put("content", "ans"),
                        ),
                    ),
                )
                .toString(),
        )
        assertEquals(
            listOf(ProviderEvent.ReasoningDelta("think"), ProviderEvent.TextDelta("ans")),
            provider.parseFrame(frame),
        )
        assertEquals(listOf(ProviderEvent.Done), provider.parseFrame(SseFrame(null, "[DONE]")))
        assertThrows(ProviderException::class.java) {
            provider.parseFrame(SseFrame(null, """{"error":{"message":"bad model"}}"""))
        }
    }

    @Test
    fun `json null stream fields never become reply text`() {
        val deepSeek = OpenAiCompatibleProvider(client, deepSeek = true)
        assertEquals(
            listOf(ProviderEvent.ReasoningDelta("think")),
            deepSeek.parseFrame(
                SseFrame(null, """{"choices":[{"delta":{"content":null,"reasoning_content":"think"}}]}"""),
            ),
        )
        assertEquals(
            listOf(ProviderEvent.TextDelta("answer")),
            deepSeek.parseFrame(
                SseFrame(null, """{"choices":[{"delta":{"content":"answer","reasoning_content":null}}]}"""),
            ),
        )
        assertEquals(
            emptyList<ProviderEvent>(),
            deepSeek.parseFrame(
                SseFrame(null, """{"choices":[{"delta":{"content":null,"reasoning_content":null}}]}"""),
            ),
        )
    }

    @Test
    fun `null fields are ignored by the other adapters too`() {
        assertEquals(
            emptyList<ProviderEvent>(),
            OpenAiProvider(client).parseFrame(
                SseFrame(null, """{"type":"response.output_text.delta","delta":null}"""),
            ),
        )
        assertEquals(
            emptyList<ProviderEvent>(),
            AnthropicProvider(client).parseFrame(
                SseFrame(null, """{"type":"content_block_start","content_block":{"type":"thinking","thinking":null}}"""),
            ),
        )
        assertEquals(
            emptyList<ProviderEvent>(),
            GeminiProvider(client).parseFrame(
                SseFrame(null, """{"candidates":[{"content":{"parts":[{"text":null}]}}]}"""),
            ),
        )
    }
}
