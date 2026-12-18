package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.Role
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
        return body
    }

    internal fun parseFrame(frame: SseFrame): List<ProviderEvent> {
        val json = parseJsonObject(frame.data) ?: return emptyList()
        val type = json.optText("type").ifEmpty { frame.event.orEmpty() }
        return when (type) {
            "content_block_start" -> {
                val block = json.optJSONObject("content_block") ?: return emptyList()
                val initial = block.optText("text").ifEmpty { block.optText("thinking") }
                if (initial.isEmpty()) emptyList()
                else if (block.optText("type") == "thinking") listOf(ProviderEvent.ReasoningDelta(initial))
                else listOf(ProviderEvent.TextDelta(initial))
            }
            "content_block_delta" -> {
                val delta = json.optJSONObject("delta") ?: return emptyList()
                when (delta.optText("type")) {
                    "text_delta" -> {
                        val text = delta.optText("text")
                        if (text.isEmpty()) emptyList() else listOf(ProviderEvent.TextDelta(text))
                    }
                    "thinking_delta" -> {
                        val thinking = delta.optText("thinking")
                        if (thinking.isEmpty()) emptyList() else listOf(ProviderEvent.ReasoningDelta(thinking))
                    }
                    else -> emptyList() // signature_delta, input_json_delta: not used in v0.1
                }
            }
            "message_stop" -> listOf(ProviderEvent.Done)
            "error" -> {
                val message = json.optJSONObject("error")?.optText("message")?.takeIf { it.isNotBlank() }
                    ?: "Anthropic returned an error."
                throw ProviderException(message)
            }
            else -> emptyList() // message_start, content_block_stop, message_delta, ping
        }
    }

    private companion object {
        const val ENDPOINT = "https://api.anthropic.com/v1/messages"
        const val API_VERSION = "2023-06-01"
    }
}
