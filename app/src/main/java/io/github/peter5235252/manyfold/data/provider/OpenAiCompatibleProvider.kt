package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Role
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

        val body = buildRequestBody(modelName, request.messages, includeUsage = deepSeek, systemPrompt = request.systemPrompt)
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
        val delta = choices.optJSONObject(0)?.optJSONObject("delta") ?: return emptyList()

        val events = ArrayList<ProviderEvent>(2)
        // DeepSeek and several local servers send JSON null for the unused
        // field (content=null during reasoning, reasoning_content=null during
        // the answer). optText keeps those nulls out of the reply text.
        val reasoning = delta.optText("reasoning_content").ifEmpty { delta.optText("reasoning") }
        if (reasoning.isNotEmpty()) events += ProviderEvent.ReasoningDelta(reasoning)
        val content = delta.optText("content")
        if (content.isNotEmpty()) events += ProviderEvent.TextDelta(content)
        return events
    }

    private companion object {
        const val DEEPSEEK_ENDPOINT = "https://api.deepseek.com/chat/completions"
    }
}
