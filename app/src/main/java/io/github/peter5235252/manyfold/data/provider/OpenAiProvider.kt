package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.toOpenAiFunction
import io.github.peter5235252.manyfold.data.providerContent
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** OpenAI Responses API adapter (API-key mode). */
class OpenAiProvider(private val client: OkHttpClient) : ChatProvider {

    private val emittedToolCallIds = mutableSetOf<String>()

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        val key = request.apiKey?.takeIf { it.isNotBlank() }
            ?: throw ProviderException("OpenAI API key is missing. Add it in Settings.")
        emittedToolCallIds.clear()
        val httpRequest = Request.Builder()
            .url(ENDPOINT)
            .header("Authorization", "Bearer $key")
            .header("Accept", "text/event-stream")
            .post(buildRequestBody(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return sseFlow(client, httpRequest, ::parseFrame)
    }

    internal fun buildRequestBody(request: ProviderRequest): JSONObject {
        val input = JSONArray()
        request.messages.forEach { message ->
            if (message.role == Role.TOOL && !message.toolCallId.isNullOrBlank()) {
                input.put(
                    JSONObject()
                        .put("type", "function_call_output")
                        .put("call_id", message.toolCallId)
                        .put("output", message.content.ifBlank { "(empty result)" }),
                )
                return@forEach
            }
            val textContent = message.textLikeContentProvided()
            if (message.role == Role.ASSISTANT) {
                if (textContent.isNotBlank()) {
                    input.put(JSONObject().put("role", "assistant").put("content", textContent))
                }
                message.toolCalls.forEach { call ->
                    input.put(
                        JSONObject()
                            .put("type", "function_call")
                            .put("call_id", call.id)
                            .put("name", call.name)
                            .put("arguments", call.arguments.ifBlank { "{}" }),
                    )
                }
                return@forEach
            }
            val mediaParts = JSONArray()
            message.attachments.forEach { attachment ->
                when (attachment.kind) {
                    AttachmentKind.IMAGE -> attachment.imageBytes()?.let { bytes ->
                        mediaParts.put(
                            JSONObject()
                                .put("type", "input_image")
                                .put(
                                    "image_url",
                                    "data:${attachment.mime.ifBlank { "image/jpeg" }};base64," +
                                        Base64.getEncoder().encodeToString(bytes),
                                ),
                        )
                    }
                    AttachmentKind.PDF -> attachment.pdfBytes()?.let { bytes ->
                        mediaParts.put(
                            JSONObject()
                                .put("type", "input_file")
                                .put("filename", attachment.name)
                                .put("file_data", "data:application/pdf;base64," + Base64.getEncoder().encodeToString(bytes)),
                        )
                    }
                    else -> Unit
                }
            }
            if (mediaParts.length() == 0) {
                if (textContent.isNotBlank()) {
                    input.put(JSONObject().put("role", "user").put("content", textContent))
                }
            } else {
                val parts = JSONArray()
                if (textContent.isNotBlank()) {
                    parts.put(JSONObject().put("type", "input_text").put("text", textContent))
                }
                for (i in 0 until mediaParts.length()) parts.put(mediaParts.get(i))
                input.put(JSONObject().put("role", "user").put("content", parts))
            }
        }
        val body = JSONObject()
            .put("model", request.model.id)
            .put("input", input)
            .put("store", false)
            .put("stream", true)
        request.systemPrompt?.takeIf { it.isNotBlank() }?.let { body.put("instructions", it) }
        request.reasoningEffort?.takeIf { it.isNotBlank() }?.let { effort ->
            body.put("reasoning", JSONObject().put("effort", effort))
        }
        val tools = JSONArray()
        request.tools.forEach { tools.put(it.toOpenAiFunction()) }
        if (request.webSearchEnabled) {
            tools.put(
                JSONObject()
                    .put("type", "web_search")
                    .put("search_context_size", "medium"),
            )
            body.put("include", JSONArray().put("web_search_call.action.sources"))
        }
        if (tools.length() > 0) body.put("tools", tools)
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        if (frame.data == "[DONE]") return listOf(ProviderEvent.Done)
        val json = parseJsonObject(frame.data) ?: return emptyList()
        val type = json.optText("type").ifEmpty { frame.event.orEmpty() }
        return when (type) {
            "response.output_text.delta" -> {
                val delta = json.optText("delta")
                if (delta.isEmpty()) emptyList() else listOf(ProviderEvent.TextDelta(delta))
            }
            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> {
                val delta = json.optText("delta")
                if (delta.isEmpty()) emptyList() else listOf(ProviderEvent.ReasoningDelta(delta))
            }
            "response.output_item.added" -> {
                val item = json.optJSONObject("item")
                if (item?.optText("type") == "web_search_call") {
                    val action = item.optJSONObject("action")
                    listOf(
                        ProviderEvent.Search(
                            queries = parseQueries(action),
                            sources = parseSources(action?.optJSONArray("sources")),
                            active = true,
                        ),
                    )
                } else {
                    emptyList()
                }
            }
            "response.output_item.done" -> {
                val item = json.optJSONObject("item")
                if (item?.optText("type") == "web_search_call") {
                    val action = item.optJSONObject("action")
                    listOf(
                        ProviderEvent.Search(
                            queries = parseQueries(action),
                            sources = parseSources(action?.optJSONArray("sources")),
                            active = false,
                        ),
                    )
                } else if (item?.optText("type") == "function_call") {
                    val call = parseToolCallItem(item)
                    if (call != null && emittedToolCallIds.add(call.id)) {
                        listOf(ProviderEvent.ToolCallRequested(call))
                    } else emptyList()
                } else {
                    emptyList()
                }
            }
            "response.web_search_call.searching", "response.web_search_call.in_progress" ->
                listOf(ProviderEvent.Search(active = true))
            "response.output_text.annotation.added" -> {
                val annotation = json.optJSONObject("annotation")
                val source = annotation?.let { annotationSource(it) }
                if (source != null) listOf(ProviderEvent.Search(sources = listOf(source))) else emptyList()
            }
            "response.completed", "response.incomplete" -> {
                val events = ArrayList<ProviderEvent>(4)
                val response = json.optJSONObject("response")
                if (response != null) {
                    val queries = LinkedHashSet<String>()
                    val sources = LinkedHashMap<String, SearchSource>()
                    val output = response.optJSONArray("output")
                    if (output != null) {
                        for (i in 0 until output.length()) {
                            val item = output.optJSONObject(i) ?: continue
                            when (item.optText("type")) {
                                "web_search_call" -> {
                                    val action = item.optJSONObject("action")
                                    queries += parseQueries(action)
                                    parseSources(action?.optJSONArray("sources")).forEach { source ->
                                        sources.putIfAbsent(source.url, source)
                                    }
                                }
                                "function_call" -> {
                                    val call = parseToolCallItem(item)
                                    if (call != null && emittedToolCallIds.add(call.id)) {
                                        events += ProviderEvent.ToolCallRequested(call)
                                    }
                                }
                                "message" -> {
                                    val content = item.optJSONArray("content") ?: continue
                                    for (c in 0 until content.length()) {
                                        val part = content.optJSONObject(c) ?: continue
                                        val annotations = part.optJSONArray("annotations") ?: continue
                                        for (a in 0 until annotations.length()) {
                                            val annotation = annotations.optJSONObject(a) ?: continue
                                            annotationSource(annotation)?.let { sources.putIfAbsent(it.url, it) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (queries.isNotEmpty() || sources.isNotEmpty()) {
                        events += ProviderEvent.Search(queries.toList(), sources.values.toList(), active = false)
                    }
                }
                events += ProviderEvent.Done
                events
            }
            "response.failed", "error" -> throw ProviderException(errorMessage(json))
            else -> emptyList()
        }
    }

    private fun parseToolCallItem(item: JSONObject): ToolCall? {
        val name = item.optText("name").trim()
        if (name.isEmpty()) return null
        val id = item.optText("call_id").trim().ifBlank { item.optText("id").trim() }
        if (id.isEmpty()) return null
        val rawArgs = item.optText("arguments").trim()
        val args = rawArgs.ifBlank { item.optJSONObject("arguments")?.toString().orEmpty().ifBlank { "{}" } }
        return ToolCall(id = id, name = name, arguments = args)
    }

    private fun parseQueries(action: JSONObject?): List<String> {
        if (action == null) return emptyList()
        val queries = LinkedHashSet<String>()
        action.optText("query").takeIf { it.isNotBlank() }?.let { queries += it.trim() }
        val array = action.optJSONArray("queries")
        if (array != null) {
            for (i in 0 until array.length()) {
                val value = if (array.isNull(i)) "" else array.optString(i)
                if (value.isNotBlank()) queries += value.trim()
            }
        }
        return queries.toList()
    }

    private fun parseSources(array: JSONArray?): List<SearchSource> {
        if (array == null) return emptyList()
        val result = LinkedHashMap<String, SearchSource>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val url = obj.optText("url").ifBlank { obj.optJSONObject("web")?.optText("url").orEmpty() }
            if (url.startsWith("http://") || url.startsWith("https://")) {
                val title = obj.optText("title").ifBlank {
                    obj.optJSONObject("web")?.optText("title").orEmpty().ifBlank { hostOf(url) }
                }
                result.putIfAbsent(url, SearchSource(url, title, obj.optText("snippet")))
            }
        }
        return result.values.toList()
    }

    private fun annotationSource(annotation: JSONObject): SearchSource? {
        val type = annotation.optText("type")
        if (type.isNotEmpty() && type != "url_citation") return null
        val url = annotation.optText("url").ifBlank { annotation.optJSONObject("url_citation")?.optText("url").orEmpty() }
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val title = annotation.optText("title").ifBlank {
            annotation.optJSONObject("url_citation")?.optText("title").orEmpty().ifBlank { hostOf(url) }
        }
        return SearchSource(url, title)
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.take(40)

    private fun errorMessage(json: JSONObject): String {
        val nested = json.optJSONObject("response")?.optJSONObject("error")
        val direct = json.optJSONObject("error")
        return nested?.optText("message")?.takeIf { it.isNotBlank() }
            ?: direct?.optText("message")?.takeIf { it.isNotBlank() }
            ?: json.optText("message").takeIf { it.isNotBlank() }
            ?: "OpenAI returned an error."
    }

    private companion object {
        const val ENDPOINT = "https://api.openai.com/v1/responses"
    }
}
