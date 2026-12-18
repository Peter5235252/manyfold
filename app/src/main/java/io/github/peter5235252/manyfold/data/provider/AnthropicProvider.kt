package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.providerContent
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Anthropic Messages API adapter (Claude Platform API key). */
class AnthropicProvider(private val client: OkHttpClient) : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        val key = request.apiKey?.takeIf { it.isNotBlank() }
            ?: throw ProviderException("Anthropic API key is missing. Add it in Settings.")
        val httpRequest = Request.Builder()
            .url(ENDPOINT)
            .header("x-api-key", key)
            .header("anthropic-version", API_VERSION)
            .header("Accept", "text/event-stream")
            .post(buildRequestBody(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return sseFlow(client, httpRequest, ::parseFrame)
    }

    internal fun buildRequestBody(request: ProviderRequest): JSONObject {
        val messages = JSONArray()
        request.messages.forEach { message ->
            val content = message.providerContent()
            if (content.isBlank()) return@forEach
            messages.put(
                JSONObject()
                    .put("role", if (message.role == Role.ASSISTANT) "assistant" else "user")
                    .put("content", content),
            )
        }
        // Thinking/effort defaults are left to the API for v0.1. max_tokens is
        // required by the Messages API and kept modest for predictable cost.
        val body = JSONObject()
            .put("model", request.model.id)
            .put("max_tokens", 4096)
            .put("stream", true)
            .put("messages", messages)
        request.systemPrompt?.takeIf { it.isNotBlank() }?.let { body.put("system", it) }
        if (request.webSearchEnabled) {
            body.put(
                "tools",
                JSONArray().put(
                    JSONObject()
                        .put("type", "web_search_20250305")
                        .put("name", "web_search")
                        .put("max_uses", 4),
                ),
            )
        }
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        val json = parseJsonObject(frame.data) ?: return emptyList()
        val type = json.optText("type").ifEmpty { frame.event.orEmpty() }
        return when (type) {
            "content_block_start" -> parseContentBlockStart(json)
            "content_block_delta" -> parseContentBlockDelta(json)
            "message_stop" -> listOf(ProviderEvent.Done)
            "error" -> {
                val message = json.optJSONObject("error")?.optText("message")?.takeIf { it.isNotBlank() }
                    ?: "Anthropic returned an error."
                throw ProviderException(message)
            }
            else -> emptyList() // message_start, content_block_stop, message_delta, ping
        }
    }

    private fun parseContentBlockStart(json: JSONObject): List<ProviderEvent> {
        val block = json.optJSONObject("content_block") ?: return emptyList()
        return when (block.optText("type")) {
            "server_tool_use" -> listOf(ProviderEvent.Search(active = true))
            "web_search_tool_result" -> {
                val content = block.optJSONArray("content")
                val sources = LinkedHashMap<String, SearchSource>()
                if (content != null) {
                    for (i in 0 until content.length()) {
                        val result = content.optJSONObject(i) ?: continue
                        if (result.optText("type") != "web_search_result") continue
                        val url = result.optText("url")
                        if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                        val title = result.optText("title").ifBlank { hostOf(url) }
                        sources.putIfAbsent(url, SearchSource(url, title))
                    }
                }
                listOf(ProviderEvent.Search(sources = sources.values.toList(), active = false))
            }
            "thinking" -> {
                val initial = block.optText("thinking")
                if (initial.isEmpty()) emptyList() else listOf(ProviderEvent.ReasoningDelta(initial))
            }
            else -> {
                val initial = block.optText("text")
                if (initial.isEmpty()) emptyList() else listOf(ProviderEvent.TextDelta(initial))
            }
        }
    }

    private fun parseContentBlockDelta(json: JSONObject): List<ProviderEvent> {
        val delta = json.optJSONObject("delta") ?: return emptyList()
        return when (delta.optText("type")) {
            "text_delta" -> {
                val text = delta.optText("text")
                if (text.isEmpty()) emptyList() else listOf(ProviderEvent.TextDelta(text))
            }
            "thinking_delta" -> {
                val thinking = delta.optText("thinking")
                if (thinking.isEmpty()) emptyList() else listOf(ProviderEvent.ReasoningDelta(thinking))
            }
            "input_json_delta" -> {
                // Server tool input arrives as partial JSON. Surface a query as
                // soon as the fragment happens to be a complete object.
                val partial = delta.optText("partial_json")
                val query = runCatching { JSONObject(partial).optText("query") }.getOrNull()
                if (query.isNullOrBlank()) emptyList()
                else listOf(ProviderEvent.Search(queries = listOf(query.trim()), active = true))
            }
            "citations_delta" -> {
                val citation = delta.optJSONObject("citation") ?: return emptyList()
                val url = citation.optText("url")
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    emptyList()
                } else {
                    val title = citation.optText("title").ifBlank { hostOf(url) }
                    val snippet = citation.optText("cited_text").take(240)
                    listOf(
                        ProviderEvent.Search(
                            sources = listOf(SearchSource(url, title, snippet)),
                            active = false,
                        ),
                    )
                }
            }
            else -> emptyList() // signature_delta, input_json_delta for client tools
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.take(40)

    private companion object {
        const val ENDPOINT = "https://api.anthropic.com/v1/messages"
        const val API_VERSION = "2026-10-21"
    }
}
