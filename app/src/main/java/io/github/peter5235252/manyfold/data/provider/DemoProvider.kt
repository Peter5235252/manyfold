package io.github.peter5235252.manyfold.data.provider

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Offline, deterministic stream used to exercise the chat UI without keys or
 * network access. It is explicitly labelled as a demo in the model picker.
 */
class DemoProvider : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> = flow {
        val reasoning = "Offline demo: no request leaves this device. " +
            "Streaming is simulated to test scrolling, rendering and memory use on low-end phones."
        emitChunks(reasoning, chunkSize = 12, delayMs = 14) { emit(ProviderEvent.ReasoningDelta(it)) }
        delay(140)

        val text = "This is Manyfold's offline demo stream. No network request was made and no AI model was called.\n\n" +
            "Use the model chip above to switch to GPT-6.3 Astra, Claude, Gemini, DeepSeek, or a local server. " +
            "Add the matching API key in Settings first.\n\n" +
            "Here is a code block so you can check rendering and copying:\n\n" +
            "```kotlin\n" +
            "fun main() {\n" +
            "    println(\"Many models. One private chat.\")\n" +
            "}\n" +
            "```\n\n" +
            "When you are ready, press + to start a new chat, or open Settings to add a provider."
        emitChunks(text, chunkSize = 7, delayMs = 16) { emit(ProviderEvent.TextDelta(it)) }
        emit(ProviderEvent.Done)
    }

    private suspend fun emitChunks(
        text: String,
        chunkSize: Int,
        delayMs: Long,
        emitChunk: suspend (String) -> Unit,
    ) {
        var index = 0
        while (index < text.length) {
            val end = minOf(index + chunkSize, text.length)
            emitChunk(text.substring(index, end))
            index = end
            delay(delayMs)
        }
    }
}
