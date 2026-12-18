package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.Attachment
import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.ToolRisk
import io.github.peter5235252.manyfold.data.ToolSpec
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProviderToolProtocolTest {

    private val client = OkHttpClient()
    private val tools = listOf(
        ToolSpec(
            name = "github_read_file",
            description = "Read a repo file",
            parameters = JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().put("repo", JSONObject().put("type", "string")))
                .put("required", org.json.JSONArray().put("repo")),
            risk = ToolRisk.READ_ONLY,
        ),
    )

    private fun request(modelId: String, messages: List<ChatMessage>, web: Boolean = false) = ProviderRequest(
        model = ModelCatalog.byId(modelId),
        messages = messages,
        apiKey = "test",
        webSearchEnabled = web,
        tools = tools,
    )

    @Test
    fun `openai sends function tools and maps assistant tool calls and results`() {
        val provider = OpenAiProvider(client)
        val messages = listOf(
            ChatMessage("1", Role.USER, "Read README"),
            ChatMessage(
                "2",
                Role.ASSISTANT,
                "",
                modelId = "gpt-6.3-astra",
                toolCalls = listOf(ToolCall("call_1", "github_read_file", """{"repo":"a/b"}""")),
            ),
            ChatMessage(
                "3",
                Role.TOOL,
                "file body",
                modelId = "gpt-6.3-astra",
                toolName = "github_read_file",
                toolCallId = "call_1",
            ),
        )
        val body = provider.buildRequestBody(request("gpt-6.3-astra", messages, web = true))
        val bodyTools = body.getJSONArray("tools")
        assertEquals("function", bodyTools.getJSONObject(0).getString("type"))
        assertEquals("github_read_file", bodyTools.getJSONObject(0).getString("name"))
        assertEquals("web_search", bodyTools.getJSONObject(1).getString("type"))
        val input = body.getJSONArray("input")
        val call = input.getJSONObject(1)
        assertEquals("function_call", call.getString("type"))
        assertEquals("call_1", call.getString("call_id"))
        val output = input.getJSONObject(2)
        assertEquals("function_call_output", output.getString("type"))
        assertEquals("file body", output.getString("output"))
    }

    @Test
    fun `openai maps text and image attachments into content parts`() {
        val provider = OpenAiProvider(client)
        val textFile = File.createTempFile("note", ".txt").apply {
            writeText("hello attachment")
            deleteOnExit()
        }
        val imageFile = File.createTempFile("pic", ".jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
            deleteOnExit()
        }
        val messages = listOf(
            ChatMessage(
                "1",
                Role.USER,
                "Look at these",
                attachments = listOf(
                    Attachment("a1", "note.txt", "text/plain", 10, AttachmentKind.TEXT, textFile.absolutePath),
                    Attachment("a2", "pic.jpg", "image/jpeg", 4, AttachmentKind.IMAGE, imageFile.absolutePath),
                ),
            ),
        )
        val body = provider.buildRequestBody(request("gpt-6.1-terra", messages))
        val content = body.getJSONArray("input").getJSONObject(0).getJSONArray("content")
        val text = (0 until content.length()).map { content.getJSONObject(it) }
        val inputText = text.first { it.getString("type") == "input_text" }.getString("text")
        assertTrue(inputText.contains("[Attached file: note.txt]"))
        assertTrue(inputText.contains("hello attachment"))
        val image = text.first { it.getString("type") == "input_image" }
        assertTrue(image.getString("image_url").startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun `openai parses function call from output item and completed without duplicates`() {
        val provider = OpenAiProvider(client)
        val done = provider.parseFrame(
            SseFrame(
                null,
                """{"type":"response.output_item.done","item":{"type":"function_call","id":"fc_1","call_id":"call_1","name":"github_read_file","arguments":"{\"repo\":\"a/b\"}"}}""",
            ),
        ).filterIsInstance<ProviderEvent.ToolCallRequested>()
        assertEquals(1, done.size)
        assertEquals("call_1", done[0].call.id)
        assertEquals("github_read_file", done[0].call.name)

        val completed = provider.parseFrame(
            SseFrame(
                null,
                """{"type":"response.completed","response":{"output":[{"type":"function_call","id":"fc_1","call_id":"call_1","name":"github_read_file","arguments":"{}"}]}}""",
            ),
        )
        assertTrue(completed.none { it is ProviderEvent.ToolCallRequested })
    }

    @Test
    fun `anthropic sends tools and maps tool_use and tool_result blocks`() {
        val provider = AnthropicProvider(client)
        val messages = listOf(
            ChatMessage(
                "1",
                Role.ASSISTANT,
                "",
                modelId = "claude-opus-5-5",
                toolCalls = listOf(ToolCall("call_1", "github_read_file", """{"repo":"a/b"}""")),
            ),
            ChatMessage(
                "2",
                Role.TOOL,
                "file body",
                modelId = "claude-opus-5-5",
                toolName = "github_read_file",
                toolCallId = "call_1",
            ),
        )
        val body = provider.buildRequestBody(request("claude-opus-5-5", messages, web = true))
        val bodyTools = body.getJSONArray("tools")
        assertEquals("github_read_file", bodyTools.getJSONObject(0).getString("name"))
        assertEquals("web_search_20250305", bodyTools.getJSONObject(1).getString("type"))
        val mapped = body.getJSONArray("messages")
        val assistant = mapped.getJSONObject(0).getJSONArray("content").getJSONObject(0)
        assertEquals("tool_use", assistant.getString("type"))
        assertEquals("call_1", assistant.getString("id"))
        assertEquals("a/b", assistant.getJSONObject("input").getString("repo"))
        val result = mapped.getJSONObject(1).getJSONArray("content").getJSONObject(0)
        assertEquals("tool_result", result.getString("type"))
        assertEquals("call_1", result.getString("tool_use_id"))
    }

    @Test
    fun `anthropic accumulates tool json deltas and emits on block stop`() {
        val provider = AnthropicProvider(client)
        val start = provider.parseFrame(
            SseFrame(
                null,
                """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"github_read_file"}}""",
            ),
        )
        assertTrue(start.isEmpty())
        assertTrue(
            provider.parseFrame(
                SseFrame(
                    null,
                    """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"repo\":"}}""",
                ),
            ).isEmpty(),
        )
        assertTrue(
            provider.parseFrame(
                SseFrame(
                    null,
                    """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"a/b\"}"}}""",
                ),
            ).isEmpty(),
        )
        val events = provider.parseFrame(
            SseFrame(null, """{"type":"content_block_stop","index":1}"""),
        )
        val call = events.filterIsInstance<ProviderEvent.ToolCallRequested>().single().call
        assertEquals("toolu_1", call.id)
        assertEquals("github_read_file", call.name)
        assertEquals("a/b", JSONObject(call.arguments).getString("repo"))
    }

    @Test
    fun `gemini sends function declarations and maps function calls and responses`() {
        val provider = GeminiProvider(client)
        val messages = listOf(
            ChatMessage(
                "1",
                Role.ASSISTANT,
                "",
                modelId = "gemini-4-carbon",
                toolCalls = listOf(ToolCall("g1", "github_read_file", """{"repo":"a/b"}""")),
            ),
            ChatMessage(
                "2",
                Role.TOOL,
                "file body",
                modelId = "gemini-4-carbon",
                toolName = "github_read_file",
                toolCallId = "g1",
            ),
        )
        val body = provider.buildRequestBody(request("gemini-4-carbon", messages, web = true))
        val bodyTools = body.getJSONArray("tools")
        assertEquals("github_read_file", bodyTools.getJSONObject(0).getJSONArray("functionDeclarations").getJSONObject(0).getString("name"))
        assertTrue(bodyTools.getJSONObject(1).has("google_search"))
        assertFalse(body.toString().contains("additionalProperties"))
        val contents = body.getJSONArray("contents")
        val callPart = contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0).getJSONObject("functionCall")
        assertEquals("github_read_file", callPart.getString("name"))
        val responsePart = contents.getJSONObject(1).getJSONArray("parts").getJSONObject(0).getJSONObject("functionResponse")
        assertEquals("file body", responsePart.getJSONObject("response").getString("content"))

        val parsed = provider.parseFrame(
            SseFrame(
                null,
                """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"github_read_file","args":{"repo":"a/b"}}}]},"finishReason":"STOP"}]}""",
            ),
        ).filterIsInstance<ProviderEvent.ToolCallRequested>()
        assertEquals(1, parsed.size)
        assertEquals("github_read_file", parsed[0].call.name)
        assertEquals("a/b", JSONObject(parsed[0].call.arguments).getString("repo"))
    }

    @Test
    fun `deepseek compatible sends tools and parses streamed tool calls`() {
        val provider = OpenAiCompatibleProvider(client, deepSeek = true)
        val messages = listOf(
            ChatMessage(
                "1",
                Role.ASSISTANT,
                "",
                modelId = "deepseek-flash",
                reasoning = "need file",
                toolCalls = listOf(ToolCall("call_1", "github_read_file", """{"repo":"a/b"}""")),
            ),
            ChatMessage(
                "2",
                Role.TOOL,
                "file body",
                modelId = "deepseek-flash",
                toolName = "github_read_file",
                toolCallId = "call_1",
            ),
        )
        val body = provider.buildRequestBody(
            modelName = "deepseek-flash",
            messages = messages,
            tools = tools,
            includeReasoningOnToolCalls = true,
        )
        val toolDef = body.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", toolDef.getString("type"))
        assertEquals("github_read_file", toolDef.getJSONObject("function").getString("name"))
        val mapped = body.getJSONArray("messages")
        val assistant = mapped.getJSONObject(0)
        assertEquals("call_1", assistant.getJSONArray("tool_calls").getJSONObject(0).getString("id"))
        assertEquals("need file", assistant.getString("reasoning_content"))
        val toolMessage = mapped.getJSONObject(1)
        assertEquals("tool", toolMessage.getString("role"))
        assertEquals("call_1", toolMessage.getString("tool_call_id"))

        val first = provider.parseFrame(
            SseFrame(
                null,
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_9","type":"function","function":{"name":"github_read_file","arguments":"{\"repo\":"}}]}}]}""",
            ),
        )
        assertTrue(first.none { it is ProviderEvent.ToolCallRequested })
        val second = provider.parseFrame(
            SseFrame(
                null,
                """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"a/b\"}"}}]},"finish_reason":"tool_calls"}]}""",
            ),
        )
        val call = second.filterIsInstance<ProviderEvent.ToolCallRequested>().single().call
        assertEquals("call_9", call.id)
        assertEquals("a/b", JSONObject(call.arguments).getString("repo"))
        assertFalse(provider.parseFrame(SseFrame(null, "[DONE]")).any { it is ProviderEvent.ToolCallRequested })
    }

    @Test
    fun `deepseek with client tools uses client web search instead of server search`() {
        val provider = OpenAiCompatibleProvider(client, deepSeek = true)
        val allTools = io.github.peter5235252.manyfold.data.BuiltInTools().specs(
            githubConnected = true,
            githubToolsEnabled = true,
            clientWebSearchEnabled = true,
        )
        val body = provider.buildRequestBody(
            modelName = "deepseek-flash",
            messages = listOf(ChatMessage("1", Role.USER, "news?")),
            deepSeekWebSearch = true,
            tools = allTools,
            includeReasoningOnToolCalls = true,
        )
        val names = body.getJSONArray("tools").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getJSONObject("function").getString("name") }
        }
        assertTrue("web_search" in names)
        assertTrue("github_search_repos" in names)
        assertFalse(body.toString().contains("deepseek_web_search"))
    }

    @Test
    fun `gemini built-in tool declarations omit unsupported json schema keywords`() {
        val allTools = io.github.peter5235252.manyfold.data.BuiltInTools().specs(
            githubConnected = true,
            githubToolsEnabled = true,
            webFetchEnabled = true,
            desktopEnabled = true,
        )
        val body = GeminiProvider(client).buildRequestBody(
            ProviderRequest(
                ModelCatalog.byId("gemini-4-hydrogen"),
                listOf(ChatMessage("1", Role.USER, "hi")),
                apiKey = "test",
                tools = allTools,
                webSearchEnabled = true,
            ),
        )
        val declarations = body.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        assertEquals(allTools.size, declarations.length())
        assertFalse(body.toString().contains("additionalProperties"))
        val readFile = (0 until declarations.length()).map { declarations.getJSONObject(it) }
            .first { it.getString("name") == "github_read_file" }
        assertTrue(readFile.getJSONObject("parameters").has("properties"))
        assertTrue(readFile.getJSONObject("parameters").has("required"))
    }
}
