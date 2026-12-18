package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.Role
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Offline, deterministic stream for trying the UI without keys or network.
 * When the desktop shell tool is enabled it also demonstrates the approval
 * loop: request one command, then acknowledge the returned tool result.
 */
class DemoProvider : ChatProvider {

    override fun stream(request: ProviderRequest): Flow<ProviderEvent> = flow {
        val desktopMode = request.systemPrompt?.contains("desktop-exec") == true
        if (desktopMode) {
            if (request.messages.lastOrNull()?.role == Role.TOOL) {
                emitChunks("Done — the command ran on the desktop. Its output is above.", 8, 18) {
                    emit(ProviderEvent.TextDelta(it))
                }
            } else {
                emitChunks("Offline demo: desktop tool test.", 12, 12) {
                    emit(ProviderEvent.ReasoningDelta(it))
                }
                delay(120)
                val text = "I'll ask the paired desktop for its kernel:\n\n" +
                    "```desktop-exec\nuname -sm\n```\n\n" +
                    "Approve the command to run it."
                emitChunks(text, 7, 16) { emit(ProviderEvent.TextDelta(it)) }
            }
            emit(ProviderEvent.Done)
            return@flow
        }

        emitChunks("Offline demo. No request left this device.", 12, 12) {
            emit(ProviderEvent.ReasoningDelta(it))
        }
        delay(120)
        val text = "Offline demo. No network request was made.\n\n" +
            "### Formatting demo\n\n" +
            "- **Bold**, *italic*, `inline code` and a [link](https://github.com/Peter5235252/manyfold)\n" +
            "- Tables, lists, quotes and task lists\n" +
            "- [x] Highlighted code blocks\n\n" +
            "| Feature | Status | Notes |\n" +
            "|:--|:--:|:--|\n" +
            "| Markdown | Ready | Headings & lists |\n" +
            "| Tables | Ready | Scroll sideways |\n" +
            "| Code | Ready | Syntax highlight |\n\n" +
            "> **Tip:** Pick a real model above and add a key in Settings, or connect a local server.\n\n" +
            "```kotlin\n" +
            "fun main() {\n" +
            "    val models = listOf(\"OpenAI\", \"Claude\", \"Gemini\", \"DeepSeek\")\n" +
            "    println(\"Many models. One private chat.\")\n" +
            "}\n" +
            "```"
        emitChunks(text, 7, 16) { emit(ProviderEvent.TextDelta(it)) }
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
