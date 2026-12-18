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

/** OpenAI Responses API adapter (API-key mode). */
class OpenAiProvider(private val client: OkHttpClient) : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> {
        val key = request.apiKey?.takeIf { it.isNotBlank() }
            ?: throw ProviderException("OpenAI API key is missing. Add it in Settings.")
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
            val content = message.providerContent()
            if (content.isBlank()) return@forEach
            input.put(
                JSONObject()
                    .put("role", if (message.role == Role.ASSISTANT) "assistant" else "user")
                    .put("content", content),
            )
        }
        // store=false keeps conversation state local. This is also required for
        // the planned Sign in with ChatGPT open-source plan-usage flow.
        val body = JSONObject()
            .put("model", request.model.id)
            .put("input", input)
            .put("store", false)
            .put("stream", true)
        request.systemPrompt?.takeIf { it.isNotBlank() }?.let { body.put("instructions", it) }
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
            "response.completed", "response.incomplete" -> listOf(ProviderEvent.Done)
            "response.failed", "error" -> throw ProviderException(errorMessage(json))
            else -> emptyList()
        }
    }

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
