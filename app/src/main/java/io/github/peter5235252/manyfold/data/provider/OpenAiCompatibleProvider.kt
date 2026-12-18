package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.SettingsStore
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.providerContent
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Chat Completions adapter for DeepSeek's hosted API and for local
 * OpenAI-compatible servers (Ollama, llama.cpp, LM Studio, vLLM).
 */
class OpenAiCompatibleProvider(
    private val client: OkHttpClient,
    private val deepSeek: Boolean,
) : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        val endpoint: String
        val modelName: String
        val bearer: String?

        if (deepSeek) {
            bearer = request.apiKey?.takeIf { it.isNotBlank() }
                ?: throw ProviderException("DeepSeek API key is missing. Add it in Settings.")
            endpoint = DEEPSEEK_ENDPOINT
            modelName = request.model.id
        } else {
            val base = request.localBaseUrl?.takeIf { it.isNotBlank() }
                ?: throw ProviderException("Local server URL is missing. Set it in Settings.")
            LocalEndpoint.validate(base)?.let { throw ProviderException(it) }
            bearer = request.apiKey?.takeIf { it.isNotBlank() }
            endpoint = LocalEndpoint.chatCompletionsUrl(base)
            modelName = request.localModel?.takeIf { it.isNotBlank() } ?: SettingsStore.DEFAULT_LOCAL_MODEL
        }

        // DeepSeek's server-side web search tool is documented for deepseek-flash
        // (V4.1 Flash); the V4 Pro compatibility model keeps plain completions.
        val deepSeekSearch = deepSeek && request.webSearchEnabled && request.model.id != "deepseek-v4-pro"
        val body = buildRequestBody(
            modelName = modelName,
            messages = request.messages,
            includeUsage = deepSeek,
            systemPrompt = request.systemPrompt,
            deepSeekWebSearch = deepSeekSearch,
        )
        val builder = Request.Builder()
            .url(endpoint)
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
        if (bearer != null) builder.header("Authorization", "Bearer $bearer")
        return sseFlow(client, builder.build(), ::parseFrame)
    }

    internal fun buildRequestBody(
        modelName: String,
        messages: List<ChatMessage>,
        includeUsage: Boolean = true,
        systemPrompt: String? = null,
        deepSeekWebSearch: Boolean = false,
    ): JSONObject {
        val array = JSONArray()
        systemPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
            array.put(JSONObject().put("role", "system").put("content", prompt))
        }
        messages.forEach { message ->
            val content = message.providerContent()
            if (content.isBlank()) return@forEach
            array.put(
                JSONObject()
                    .put("role", if (message.role == Role.ASSISTANT) "assistant" else "user")
                    .put("content", content),
            )
        }
        val body = JSONObject()
            .put("model", modelName)
            .put("messages", array)
            .put("stream", true)
        if (includeUsage) {
            body.put("stream_options", JSONObject().put("include_usage", true))
        }
        if (deepSeekWebSearch) {
            body.put(
                "tools",
                JSONArray().put(
                    JSONObject()
                        .put("type", "deepseek_web_search")
                        .put("name", "deepseek_web_search"),
                ),
            )
        }
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        if (frame.data == "[DONE]") return listOf(ProviderEvent.Done)
        val json = parseJsonObject(frame.data) ?: return emptyList()
        json.optJSONObject("error")?.let {
            throw ProviderException(it.optText("message").takeIf { m -> m.isNotBlank() } ?: "Provider returned an error.")
        }
        val choices = json.optJSONArray("choices") ?: return emptyList()
        if (choices.length() == 0) return emptyList()
        val choice = choices.optJSONObject(0) ?: return emptyList()
        val events = ArrayList<ProviderEvent>(4)
        val delta = choice.optJSONObject("delta")

        if (delta != null) {
            // DeepSeek and several local servers send JSON null for the unused
            // field (content=null during reasoning, reasoning_content=null during
            // the answer). optText keeps those nulls out of the reply text.
            val reasoning = delta.optText("reasoning_content").ifEmpty { delta.optText("reasoning") }
            if (reasoning.isNotEmpty()) events += ProviderEvent.ReasoningDelta(reasoning)
            val content = delta.optText("content")
            if (content.isNotEmpty()) events += ProviderEvent.TextDelta(content)

            // Final DeepSeek web-search chunk carries complete calls + citations.
            val queries = LinkedHashSet<String>()
            val sources = LinkedHashMap<String, SearchSource>()
            delta.optJSONArray("server_tool_calls")?.let { steps ->
                for (i in 0 until steps.length()) {
                    val step = steps.optJSONObject(i) ?: continue
                    val calls = step.optJSONArray("calls") ?: continue
                    for (c in 0 until calls.length()) {
                        val call = calls.optJSONObject(c) ?: continue
                        collectDeepSeekCall(call, queries, sources)
                    }
                }
            }
            delta.optJSONArray("annotations")?.let { annotations ->
                for (i in 0 until annotations.length()) {
                    val annotation = annotations.optJSONObject(i) ?: continue
                    val citation = annotation.optJSONObject("url_citation") ?: annotation
                    val url = citation.optText("url")
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        val title = citation.optText("title").ifBlank { hostOf(url) }
                        sources.putIfAbsent(url, SearchSource(url, title))
                    }
                }
            }
            if (queries.isNotEmpty() || sources.isNotEmpty()) {
                events += ProviderEvent.Search(queries.toList(), sources.values.toList(), active = false)
            }
        }

        // Streaming progress events are an extension field next to `delta`.
        choice.optJSONObject("server_tool_event")?.let { event ->
            val type = event.optText("type")
            if (type == "call_started" || type == "call_completed") {
                val call = event.optJSONObject("call")
                val queries = LinkedHashSet<String>()
                val sources = LinkedHashMap<String, SearchSource>()
                if (call != null) collectDeepSeekCall(call, queries, sources)
                events += ProviderEvent.Search(queries.toList(), sources.values.toList(), active = type == "call_started")
            }
        }
        return events
    }

    private fun collectDeepSeekCall(
        call: JSONObject,
        queries: MutableSet<String>,
        sources: MutableMap<String, SearchSource>,
    ) {
        val action = call.optJSONObject("action")
        action?.optJSONArray("queries")?.let { array ->
            for (i in 0 until array.length()) {
                val value = if (array.isNull(i)) "" else array.optString(i)
                if (value.isNotBlank()) queries += value.trim()
            }
        }
        call.optJSONArray("sources")?.let { array ->
            for (i in 0 until array.length()) {
                val source = array.optJSONObject(i) ?: continue
                val url = source.optText("url")
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    val title = source.optText("title").ifBlank { source.optText("site_name").ifBlank { hostOf(url) } }
                    sources.putIfAbsent(url, SearchSource(url, title, source.optText("snippet").take(240)))
                }
            }
        }
        call.optJSONObject("page")?.let { page ->
            val url = page.optText("url")
            if (url.startsWith("http://") || url.startsWith("https://")) {
                sources.putIfAbsent(url, SearchSource(url, page.optText("title").ifBlank { hostOf(url) }))
            }
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.take(40)

    private companion object {
        const val DEEPSEEK_ENDPOINT = "https://api.deepseek.com/chat/completions"
    }
}
