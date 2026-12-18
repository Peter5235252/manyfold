package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSearchProtocolTest {

    private val client = OkHttpClient()
    private val userMessage = ChatMessage(id = "1", role = Role.USER, content = "What happened today?")

    private fun request(modelId: String, web: Boolean) = ProviderRequest(
        model = ModelCatalog.byId(modelId),
        messages = listOf(userMessage),
        apiKey = "test",
        systemPrompt = "Current date and time: Friday, 18 December 2026, 12:00 (afternoon; Europe/Budapest, UTC+01:00).",
        webSearchEnabled = web,
    )

    private fun searchEvents(events: List<ProviderEvent>) = events.filterIsInstance<ProviderEvent.Search>()

    // ---- OpenAI Responses --------------------------------------------------

    @Test
    fun `openai request adds web_search tool and source include only when enabled`() {
        val provider = OpenAiProvider(client)
        val withWeb = provider.buildRequestBody(request("gpt-6.3-astra", web = true))
        val tools = withWeb.getJSONArray("tools")
        assertEquals("web_search", tools.getJSONObject(0).getString("type"))
        assertEquals("web_search_call.action.sources", withWeb.getJSONArray("include").getString(0))

        val without = provider.buildRequestBody(request("gpt-6.3-astra", web = false))
        assertFalse(without.has("tools"))
        assertFalse(without.has("include"))
    }

    @Test
    fun `openai gpt-6_1 terra and gpt-6 luna send their model IDs and web search tool`() {
        val provider = OpenAiProvider(client)
        for (id in listOf("gpt-6.1-terra", "gpt-6-luna")) {
            val body = provider.buildRequestBody(request(id, web = true))
            assertEquals(id, body.getString("model"))
            assertEquals("web_search", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        }
    }

    @Test
    fun `openai parses web search progress sources and annotations`() {
        val provider = OpenAiProvider(client)
        val started = searchEvents(
            provider.parseFrame(
                SseFrame(
                    "response.output_item.added",
                    """{"type":"response.output_item.added","item":{"type":"web_search_call","action":{"type":"search","queries":["GPT-6.3 news"]}}}""",
                ),
            ),
        ).single()
        assertEquals(listOf("GPT-6.3 news"), started.queries)
        assertTrue(started.active)
        assertTrue(started.sources.isEmpty())

        val done = searchEvents(
            provider.parseFrame(
                SseFrame(
                    "response.output_item.done",
                    """{"type":"response.output_item.done","item":{"type":"web_search_call","action":{"type":"search","queries":["GPT-6.3 news"],"sources":[{"type":"url","url":"https://openai.com/index/introducing-gpt-6-3-astra","title":"GPT-6.3 Astra"}]}}}""",
                ),
            ),
        ).single()
        assertFalse(done.active)
        assertEquals("https://openai.com/index/introducing-gpt-6-3-astra", done.sources.single().url)
        assertEquals("GPT-6.3 Astra", done.sources.single().title)

        val annotation = searchEvents(
            provider.parseFrame(
                SseFrame(
                    "response.output_text.annotation.added",
                    """{"type":"response.output_text.annotation.added","annotation":{"type":"url_citation","url":"https://example.com/a","title":"Example"}}""",
                ),
            ),
        ).single()
        assertEquals("https://example.com/a", annotation.sources.single().url)

        val completed = provider.parseFrame(
            SseFrame(
                "response.completed",
                """{"type":"response.completed","response":{"output":[{"type":"web_search_call","action":{"type":"search","queries":["q1"],"sources":[{"type":"url","url":"https://a.example/1","title":"A"}]}},{"type":"message","content":[{"type":"output_text","text":"Answer","annotations":[{"type":"url_citation","url":"https://b.example/2","title":"B"}]}]}]}}""",
            ),
        )
        assertEquals(ProviderEvent.Done, completed.last())
        val finalSearch = completed.filterIsInstance<ProviderEvent.Search>().single()
        assertEquals(listOf("q1"), finalSearch.queries)
        assertEquals(listOf("https://a.example/1", "https://b.example/2"), finalSearch.sources.map { it.url })
    }

    // ---- Anthropic Messages ------------------------------------------------

    @Test
    fun `anthropic request adds basic web search tool only when enabled`() {
        val provider = AnthropicProvider(client)
        val withWeb = provider.buildRequestBody(request("claude-opus-5-5", web = true))
        val tool = withWeb.getJSONArray("tools").getJSONObject(0)
        assertEquals("web_search_20250305", tool.getString("type"))
        assertEquals("web_search", tool.getString("name"))
        assertEquals(4, tool.getInt("max_uses"))
        assertFalse(provider.buildRequestBody(request("claude-opus-5-5", web = false)).has("tools"))
    }

    @Test
    fun `anthropic parses server tool use results and citation deltas`() {
        val provider = AnthropicProvider(client)
        val started = searchEvents(
            provider.parseFrame(
                SseFrame(null, """{"type":"content_block_start","content_block":{"type":"server_tool_use","id":"srvtoolu_1","name":"web_search"}}"""),
            ),
        ).single()
        assertTrue(started.active)

        val query = searchEvents(
            provider.parseFrame(
                SseFrame(null, """{"type":"content_block_delta","delta":{"type":"input_json_delta","partial_json":"{\"query\":\"current weather\"}"}}"""),
            ),
        ).single()
        assertEquals(listOf("current weather"), query.queries)

        val result = searchEvents(
            provider.parseFrame(
                SseFrame(
                    null,
                    """{"type":"content_block_start","content_block":{"type":"web_search_tool_result","content":[{"type":"web_search_result","url":"https://weather.example/today","title":"Today's weather"}]}}""",
                ),
            ),
        ).single()
        assertFalse(result.active)
        assertEquals("https://weather.example/today", result.sources.single().url)

        val citation = searchEvents(
            provider.parseFrame(
                SseFrame(
                    null,
                    """{"type":"content_block_delta","delta":{"type":"citations_delta","citation":{"type":"web_search_result_location","url":"https://news.example/x","title":"News","cited_text":"It rained."}}}""",
                ),
            ),
        ).single()
        assertEquals("https://news.example/x", citation.sources.single().url)
        assertEquals("It rained.", citation.sources.single().snippet)

        assertEquals(
            listOf(ProviderEvent.TextDelta("Hello")),
            provider.parseFrame(SseFrame(null, """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Hello"}}""")),
        )
    }

    // ---- Gemini ------------------------------------------------------------

    @Test
    fun `gemini request adds google_search tool only when enabled`() {
        val provider = GeminiProvider(client)
        val withWeb = provider.buildRequestBody(request("gemini-4-carbon", web = true))
        assertTrue(withWeb.getJSONArray("tools").getJSONObject(0).has("google_search"))
        assertFalse(provider.buildRequestBody(request("gemini-4-carbon", web = false)).has("tools"))
    }

    @Test
    fun `gemini parses grounding metadata into search queries and sources`() {
        val provider = GeminiProvider(client)
        val events = provider.parseFrame(
            SseFrame(
                null,
                """{"candidates":[{"content":{"parts":[{"text":"Fresh answer"}]},"groundingMetadata":{"webSearchQueries":["gemini 4 news"],"groundingChunks":[{"web":{"uri":"https://blog.google/gemini-4","title":"Gemini 4"}},{"web":{"uri":"https://blog.google/gemini-4","title":"Gemini 4"}}]}}]}""",
            ),
        )
        assertEquals(ProviderEvent.TextDelta("Fresh answer"), events.filterIsInstance<ProviderEvent.TextDelta>().single())
        val search = events.filterIsInstance<ProviderEvent.Search>().single()
        assertEquals(listOf("gemini 4 news"), search.queries)
        assertEquals(1, search.sources.size)
        assertEquals("https://blog.google/gemini-4", search.sources.single().url)
        assertFalse(search.active)
    }

    // ---- DeepSeek Chat Completions -----------------------------------------

    @Test
    fun `deepseek request adds deepseek_web_search only when requested`() {
        val provider = OpenAiCompatibleProvider(client, deepSeek = true)
        val withWeb = provider.buildRequestBody(
            "deepseek-flash",
            listOf(userMessage),
            includeUsage = true,
            systemPrompt = "sys",
            deepSeekWebSearch = true,
        )
        val tool = withWeb.getJSONArray("tools").getJSONObject(0)
        assertEquals("deepseek_web_search", tool.getString("type"))
        assertEquals("deepseek_web_search", tool.getString("name"))
        val without = provider.buildRequestBody("deepseek-flash", listOf(userMessage), deepSeekWebSearch = false)
        assertFalse(without.has("tools"))
    }

    @Test
    fun `deepseek parses server tool events and final calls plus annotations`() {
        val provider = OpenAiCompatibleProvider(client, deepSeek = true)

        val started = provider.parseFrame(
            SseFrame(
                null,
                """{"choices":[{"delta":{},"server_tool_event":{"type":"call_started","call":{"type":"deepseek_web_search","kind":"search","action":{"type":"search","queries":["DeepSeek V4.1 news"]}}}}]}""",
            ),
        ).filterIsInstance<ProviderEvent.Search>().single()
        assertEquals(listOf("DeepSeek V4.1 news"), started.queries)
        assertTrue(started.active)

        val completed = provider.parseFrame(
            SseFrame(
                null,
                """{"choices":[{"delta":{},"server_tool_event":{"type":"call_completed","call":{"type":"deepseek_web_search","status":"completed","sources":[{"type":"url","url":"https://api-docs.deepseek.com/news/news261214","title":"DeepSeek V4.1 Flash 1214","snippet":"More autonomy"}]}}}]}""",
            ),
        ).filterIsInstance<ProviderEvent.Search>().single()
        assertFalse(completed.active)
        assertEquals("https://api-docs.deepseek.com/news/news261214", completed.sources.single().url)

        val finalEvents = provider.parseFrame(
            SseFrame(
                null,
                """{"choices":[{"delta":{"content":"It shipped.","server_tool_calls":[{"index":0,"calls":[{"type":"deepseek_web_search","kind":"search","action":{"type":"search","queries":["DeepSeek V4.1"]},"sources":[{"type":"url","url":"https://a.example/deepseek","title":"A","snippet":"snip"}]}]}],"annotations":[{"type":"url_citation","url_citation":{"url":"https://b.example/deepseek","title":"B"}}]}}]}""",
            ),
        )
        assertEquals(ProviderEvent.TextDelta("It shipped."), finalEvents.first())
        val finalSearch = finalEvents.filterIsInstance<ProviderEvent.Search>().single()
        assertEquals(listOf("DeepSeek V4.1"), finalSearch.queries)
        assertEquals(listOf("https://a.example/deepseek", "https://b.example/deepseek"), finalSearch.sources.map { it.url })
        assertEquals("snip", finalSearch.sources.first().snippet)
    }

    // ---- Demo --------------------------------------------------------------

    @Test
    fun `demo emits a clearly simulated search only when web search is enabled`() = runBlocking {
        val model = ModelCatalog.byId("demo-stream")
        val withWeb = DemoProvider().stream(
            ProviderRequest(model, listOf(userMessage), apiKey = null, webSearchEnabled = true),
        ).toList().filterIsInstance<ProviderEvent.Search>()
        assertTrue(withWeb.any { it.active })
        val finished = withWeb.last()
        assertFalse(finished.active)
        assertTrue(finished.queries.isNotEmpty())
        assertTrue(finished.sources.isNotEmpty())
        assertTrue(finished.sources.all { it.url.startsWith("https://") })
        assertEquals(SearchSource::class.java, finished.sources.first()::class.java)

        val without = DemoProvider().stream(
            ProviderRequest(model, listOf(userMessage), apiKey = null, webSearchEnabled = false),
        ).toList().filterIsInstance<ProviderEvent.Search>()
        assertTrue(without.isEmpty())
    }
}
