package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.ToolSpec
import io.github.peter5235252.manyfold.data.optText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException

data class ProviderRequest(
    val model: ModelSpec,
    val messages: List<ChatMessage>,
    val apiKey: String?,
    val localBaseUrl: String? = null,
    val localModel: String? = null,
    /** System instructions, always prefixed with the current date/time. */
    val systemPrompt: String? = null,
    /** Whether provider-native web search should be enabled for this request. */
    val webSearchEnabled: Boolean = false,
    /** Client-side tools exposed to the model via provider-native function calling. */
    val tools: List<ToolSpec> = emptyList(),
    /** Selected provider-native reasoning effort, or null for the provider default. */
    val reasoningEffort: String? = null,
)

sealed interface ProviderEvent {
    data class TextDelta(val text: String) : ProviderEvent
    data class ReasoningDelta(val text: String) : ProviderEvent
    /** Incremental web-search activity: queries, sources, and whether a search is in progress. */
    data class Search(
        val queries: List<String> = emptyList(),
        val sources: List<SearchSource> = emptyList(),
        val active: Boolean = false,
    ) : ProviderEvent
    /** A complete provider-native client tool call requested by the model. */
    data class ToolCallRequested(val call: ToolCall) : ProviderEvent
    data object Done : ProviderEvent
}

class ProviderException(message: String, val statusCode: Int? = null) : Exception(message)

interface ChatProvider {
    fun stream(request: ProviderRequest): Flow<ProviderEvent>
}

internal val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** One Server-Sent Events frame as defined by the WHATWG event-stream format. */
internal data class SseFrame(val event: String?, val data: String)

/**
 * Incremental SSE parser. Feed it one line at a time (without line endings);
 * it returns a frame when a blank line terminates an event with data.
 */
internal class SseAccumulator {
    private val data = StringBuilder()
    private var event: String? = null
    private var hasData = false

    fun line(rawLine: String): SseFrame? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(':')) return null

        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(' ')) value = value.substring(1)

        when (field) {
            "event" -> event = value
            "data" -> {
                if (hasData) data.append('\n')
                data.append(value)
                hasData = true
            }
        }
        return null
    }

    fun dispatch(): SseFrame? {
        if (!hasData) {
            event = null
            return null
        }
        val frame = SseFrame(event, data.toString())
        data.setLength(0)
        event = null
        hasData = false
        return frame
    }
}

/**
 * Executes an SSE request on the IO dispatcher and maps each frame with [parse].
 * Cancelling the collecting coroutine cancels the underlying OkHttp call, which
 * unblocks a pending read instead of leaking a socket until the next token.
 */
internal fun sseFlow(
    client: OkHttpClient,
    request: Request,
    parse: (SseFrame) -> List<ProviderEvent>,
): Flow<ProviderEvent> = flow {
    val call = client.newCall(request)
    val completion = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
        if (cause != null) call.cancel()
    }
    try {
        call.execute().use { response ->
            if (!response.isSuccessful) throw httpError(response)
            val source = response.body.source()
            val accumulator = SseAccumulator()
            while (true) {
                val line = source.readUtf8Line() ?: break
                val frame = accumulator.line(line) ?: continue
                for (event in parse(frame)) emit(event)
            }
            accumulator.dispatch()?.let { frame ->
                for (event in parse(frame)) emit(event)
            }
        }
    } catch (error: IOException) {
        // If we cancelled the call ourselves, propagate cancellation rather than
        // showing a misleading "network error" after the user pressed Stop.
        currentCoroutineContext().ensureActive()
        throw ProviderException(
            "Network error while contacting ${request.url.host}. Check your connection and try again.",
        )
    } finally {
        completion?.dispose()
    }
}.flowOn(Dispatchers.IO)

internal fun httpError(response: Response): ProviderException {
    val code = response.code
    val raw = runCatching { response.body.string() }.getOrDefault("")
    val detail = extractErrorDetail(raw)
    val message = when (code) {
        400 -> if (detail != null) "Request rejected (400): $detail" else "Request rejected (400). Check the model name and settings."
        401, 403 -> "Authentication failed ($code). Check the API key in Settings."
        404 -> if (detail != null) "Endpoint or model not found (404): $detail" else "Endpoint or model not found (404). Check the model name or server URL."
        429 -> if (detail != null) "Rate limit or quota exceeded (429): $detail" else "Rate limit or quota exceeded (429). Wait a moment or check your plan."
        in 500..599 -> "The provider is having trouble ($code). Try again shortly."
        else -> if (detail != null) "Request failed ($code): $detail" else "Request failed (HTTP $code)."
    }
    return ProviderException(message, code)
}

internal fun extractErrorDetail(raw: String): String? {
    if (raw.isBlank()) return null
    val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
    val candidates = sequenceOf(
        json.optJSONObject("error")?.optText("message"),
        json.optText("error").takeIf { it.isNotBlank() && !it.startsWith('{') },
        json.optJSONObject("response")?.optJSONObject("error")?.optText("message"),
        json.optText("message"),
        json.optText("detail"),
    )
    return candidates.firstOrNull { !it.isNullOrBlank() }
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.take(180)
}

internal fun parseJsonObject(text: String): JSONObject? =
    runCatching { JSONObject(text) }.getOrNull()
