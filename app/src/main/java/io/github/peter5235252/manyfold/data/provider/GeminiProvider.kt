package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.toGeminiFunctionDeclaration
import io.github.peter5235252.manyfold.data.providerContent
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Google Gemini API adapter using streamGenerateContent?alt=sse. */
class GeminiProvider(private val client: OkHttpClient) : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        val key = request.apiKey?.takeIf { it.isNotBlank() }
            ?: throw ProviderException("Gemini API key is missing. Add it in Settings.")
        val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
            "${request.model.id}:streamGenerateContent?alt=sse"
        val httpRequest = Request.Builder()
            .url(url)
            .header("x-goog-api-key", key)
            .header("Accept", "text/event-stream")
            .post(buildRequestBody(request).toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        return sseFlow(client, httpRequest, ::parseFrame)
    }

    internal fun buildRequestBody(request: ProviderRequest): JSONObject {
        val contents = JSONArray()
        request.messages.forEach { message ->
            if (message.role == Role.TOOL && !message.toolCallId.isNullOrBlank()) {
                contents.put(
                    JSONObject()
                        .put("role", "user")
                        .put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "functionResponse",
                                    JSONObject()
                                        .put("name", message.toolName ?: "tool")
                                        .put("response", JSONObject().put("content", message.content.ifBlank { "(empty result)" })),
                                ),
                            ),
                        ),
                )
                return@forEach
            }
            val role = if (message.role == Role.ASSISTANT) "model" else "user"
            val parts = JSONArray()
            val text = message.textLikeContentProvided()
            if (text.isNotBlank()) parts.put(JSONObject().put("text", text))
            if (message.role == Role.USER) {
                message.attachments.forEach { attachment ->
                    val mime = when (attachment.kind) {
                        AttachmentKind.IMAGE -> attachment.mime.ifBlank { "image/jpeg" }
                        AttachmentKind.PDF -> "application/pdf"
                        else -> null
                    } ?: return@forEach
                    val bytes = when (attachment.kind) {
                        AttachmentKind.IMAGE -> attachment.imageBytes()
                        AttachmentKind.PDF -> attachment.pdfBytes()
                        else -> null
                    } ?: return@forEach
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", mime)
                                .put("data", Base64.getEncoder().encodeToString(bytes)),
                        ),
                    )
                }
            }
            if (message.role == Role.ASSISTANT) {
                message.toolCalls.forEach { call ->
                    val args = runCatching { JSONObject(call.arguments.ifBlank { "{}" }) }.getOrDefault(JSONObject())
                    parts.put(
                        JSONObject().put(
                            "functionCall",
                            JSONObject().put("name", call.name).put("args", args),
                        ),
                    )
                }
            }
            if (parts.length() > 0) {
                contents.put(JSONObject().put("role", role).put("parts", parts))
            }
        }
        val generationConfig = JSONObject().put("maxOutputTokens", 4096)
        request.reasoningEffort?.takeIf { it.isNotBlank() }?.let { effort ->
            generationConfig.put("thinkingConfig", JSONObject().put("thinkingLevel", effort))
        }
        val body = JSONObject()
            .put("contents", contents)
            .put("generationConfig", generationConfig)
        request.systemPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
            body.put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt))),
            )
        }
        val tools = JSONArray()
        if (request.tools.isNotEmpty()) {
            tools.put(
                JSONObject().put(
                    "functionDeclarations",
                    JSONArray().apply { request.tools.forEach { put(it.toGeminiFunctionDeclaration()) } },
                ),
            )
        }
        if (request.webSearchEnabled) {
            tools.put(JSONObject().put("google_search", JSONObject()))
        }
        if (tools.length() > 0) body.put("tools", tools)
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        val json = parseJsonObject(frame.data) ?: return emptyList()
        json.optJSONObject("error")?.let {
            throw ProviderException(it.optText("message").takeIf { m -> m.isNotBlank() } ?: "Gemini returned an error.")
        }
        json.optJSONObject("promptFeedback")?.optText("blockReason")?.takeIf { it.isNotBlank() }?.let {
            throw ProviderException("Gemini blocked the prompt ($it).")
        }

        val candidate = json.optJSONArray("candidates")?.optJSONObject(0) ?: return emptyList()
        val events = ArrayList<ProviderEvent>(4)

        // Grounding with Google Search: queries and web sources arrive in
        // groundingMetadata, usually on the final chunks.
        val grounding = candidate.optJSONObject("groundingMetadata")
        if (grounding != null) {
            val queries = LinkedHashSet<String>()
            grounding.optJSONArray("webSearchQueries")?.let { array ->
                for (i in 0 until array.length()) {
                    val value = if (array.isNull(i)) "" else array.optString(i)
                    if (value.isNotBlank()) queries += value.trim()
                }
            }
            val sources = LinkedHashMap<String, SearchSource>()
            grounding.optJSONArray("groundingChunks")?.let { chunks ->
                for (i in 0 until chunks.length()) {
                    val chunk = chunks.optJSONObject(i) ?: continue
                    val web = chunk.optJSONObject("web") ?: chunk.optJSONObject("retrievedContext") ?: continue
                    val url = web.optText("uri").ifBlank { web.optText("url") }
                    if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                    val title = web.optText("title").ifBlank { hostOf(url) }
                    sources.putIfAbsent(url, SearchSource(url, title))
                }
            }
            if (queries.isNotEmpty() || sources.isNotEmpty()) {
                events += ProviderEvent.Search(queries.toList(), sources.values.toList(), active = false)
            }
        }

        val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val functionCall = part.optJSONObject("functionCall")
                if (functionCall != null) {
                    val name = functionCall.optText("name")
                    if (name.isNotBlank()) {
                        val args = functionCall.optJSONObject("args")?.toString() ?: "{}"
                        events += ProviderEvent.ToolCallRequested(
                            ToolCall(id = UUID.randomUUID().toString(), name = name, arguments = args),
                        )
                    }
                    continue
                }
                val text = part.optText("text")
                if (text.isEmpty()) continue
                if (part.optBoolean("thought", false)) {
                    events += ProviderEvent.ReasoningDelta(text)
                } else {
                    events += ProviderEvent.TextDelta(text)
                }
            }
        }
        val finishReason = candidate.optText("finishReason")
        if (events.isEmpty() && finishReason.isNotEmpty() && finishReason != "STOP" && finishReason != "MAX_TOKENS") {
            if (finishReason != "FINISH_REASON_UNSPECIFIED") {
                throw ProviderException("Gemini stopped the response ($finishReason).")
            }
        }
        return events
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url.take(40)
}
