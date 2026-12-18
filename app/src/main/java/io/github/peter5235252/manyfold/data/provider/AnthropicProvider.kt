package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.toAnthropicTool
import io.github.peter5235252.manyfold.data.providerContent
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Anthropic Messages API adapter (Claude Platform API key). */
class AnthropicProvider(private val client: OkHttpClient) : ChatProvider {

    private data class PendingTool(val id: String, val name: String, val json: StringBuilder = StringBuilder())
    private val blockTypes = mutableMapOf<Int, String>()
    private val pendingTools = mutableMapOf<Int, PendingTool>()

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        blockTypes.clear()
        pendingTools.clear()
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
        var i = 0
        while (i < request.messages.size) {
            val message = request.messages[i]
            if (message.role == Role.TOOL && !message.toolCallId.isNullOrBlank()) {
                val blocks = JSONArray()
                while (i < request.messages.size) {
                    val tool = request.messages[i]
                    if (tool.role != Role.TOOL || tool.toolCallId.isNullOrBlank()) break
                    blocks.put(
                        JSONObject()
                            .put("type", "tool_result")
                            .put("tool_use_id", tool.toolCallId)
                            .put("content", tool.content.ifBlank { "(empty result)" })
                            .put("is_error", tool.isError),
                    )
                    i++
                }
                messages.put(JSONObject().put("role", "user").put("content", blocks))
                continue
            }
            if (message.role == Role.ASSISTANT && message.toolCalls.isNotEmpty()) {
                val blocks = JSONArray()
                if (message.content.isNotBlank()) {
                    blocks.put(JSONObject().put("type", "text").put("text", message.content))
                }
                message.toolCalls.forEach { call ->
                    val input = runCatching { JSONObject(call.arguments.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                    blocks.put(
                        JSONObject()
                            .put("type", "tool_use")
                            .put("id", call.id)
                            .put("name", call.name)
                            .put("input", input),
                    )
                }
                messages.put(JSONObject().put("role", "assistant").put("content", blocks))
                i++
                continue
            }
            val text = message.textLikeContentProvided()
            val media = if (message.role == Role.USER) {
                message.attachments.filter { it.kind == AttachmentKind.IMAGE || it.kind == AttachmentKind.PDF }
            } else emptyList()
            if (media.isEmpty()) {
                if (text.isNotBlank()) {
                    messages.put(
                        JSONObject()
                            .put("role", if (message.role == Role.ASSISTANT) "assistant" else "user")
                            .put("content", text),
                    )
                }
            } else {
                val blocks = JSONArray()
                if (text.isNotBlank()) blocks.put(JSONObject().put("type", "text").put("text", text))
                media.forEach { attachment ->
                    when (attachment.kind) {
                        AttachmentKind.IMAGE -> attachment.imageBytes()?.let { bytes ->
                            blocks.put(
                                JSONObject()
                                    .put("type", "image")
                                    .put(
                                        "source",
                                        JSONObject()
                                            .put("type", "base64")
                                            .put("media_type", attachment.mime.ifBlank { "image/jpeg" })
                                            .put("data", Base64.getEncoder().encodeToString(bytes)),
                                    ),
                            )
                        }
                        AttachmentKind.PDF -> attachment.pdfBytes()?.let { bytes ->
                            blocks.put(
                                JSONObject()
                                    .put("type", "document")
                                    .put(
                                        "source",
                                        JSONObject()
                                            .put("type", "base64")
                                            .put("media_type", "application/pdf")
                                            .put("data", Base64.getEncoder().encodeToString(bytes)),
                                    )
                                    .put("title", attachment.name),
                            )
                        }
                        else -> Unit
                    }
                }
                if (blocks.length() > 0) {
                    messages.put(JSONObject().put("role", "user").put("content", blocks))
                }
            }
            i++
        }
        // Thinking/effort defaults are left to the API for v0.1. max_tokens is
        // required by the Messages API and kept modest for predictable cost.
        val body = JSONObject()
            .put("model", request.model.id)
            .put("max_tokens", 4096)
            .put("stream", true)
            .put("messages", messages)
        request.systemPrompt?.takeIf { it.isNotBlank() }?.let { body.put("system", it) }
        request.reasoningEffort?.takeIf { it.isNotBlank() }?.let { effort ->
            body.put("output_config", JSONObject().put("effort", effort))
        }
        val tools = JSONArray()
        request.tools.forEach { tools.put(it.toAnthropicTool()) }
        if (request.webSearchEnabled) {
            tools.put(
                JSONObject()
                    .put("type", "web_search_20250305")
                    .put("name", "web_search")
                    .put("max_uses", 4),
            )
        }
        if (tools.length() > 0) body.put("tools", tools)
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        val json = parseJsonObject(frame.data) ?: return emptyList()
        val type = json.optText("type").ifEmpty { frame.event.orEmpty() }
        return when (type) {
            "content_block_start" -> parseContentBlockStart(json)
            "content_block_delta" -> parseContentBlockDelta(json)
            "content_block_stop" -> {
                val index = json.optInt("index", -1)
                val pending = pendingTools.remove(index)
                if (pending != null) {
                    val args = pending.json.toString().trim().ifBlank { "{}" }
                    val safeJson = runCatching { JSONObject(args).toString() }.getOrDefault("{}")
                    listOf(
                        ProviderEvent.ToolCallRequested(
                            ToolCall(id = pending.id, name = pending.name, arguments = safeJson),
                        ),
                    )
                } else emptyList()
            }
            "message_stop" -> {
                val remaining = pendingTools.values.map { pending ->
                    val safeJson = runCatching {
                        JSONObject(pending.json.toString().trim().ifBlank { "{}" }).toString()
                    }.getOrDefault("{}")
                    ProviderEvent.ToolCallRequested(ToolCall(pending.id, pending.name, safeJson))
                }
                pendingTools.clear()
                remaining + ProviderEvent.Done
            }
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
        val index = json.optInt("index", -1)
        val type = block.optText("type")
        blockTypes[index] = type
        if (type == "tool_use") {
            pendingTools[index] = PendingTool(
                id = block.optText("id").ifBlank { "tool_$index" },
                name = block.optText("name"),
            )
            block.optJSONObject("input")?.let { initial ->
                if (initial.length() > 0) pendingTools[index]?.json?.append(initial.toString())
            }
            return emptyList()
        }
        return when (type) {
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
                val index = json.optInt("index", -1)
                val partial = delta.optText("partial_json")
                if (blockTypes[index] == "tool_use") {
                    pendingTools[index]?.json?.append(partial)
                    return emptyList()
                }
                // Server tool input arrives as partial JSON. Surface a query as
                // soon as the fragment happens to be a complete object.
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
