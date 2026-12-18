package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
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
        if (request.webSearchEnabled) emitSimulatedSearch { emit(it) }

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

    /** Demo-only, offline stand-in for provider-native web search; clearly not a live query. */
    private suspend fun emitSimulatedSearch(emit: suspend (ProviderEvent) -> Unit) {
        emit(ProviderEvent.Search(active = true))
        delay(220)
        emit(
            ProviderEvent.Search(
                queries = listOf("Manyfold open-source Android AI chat client"),
                sources = listOf(
                    SearchSource(
                        url = "https://github.com/Peter5235252/manyfold",
                        title = "Manyfold on GitHub",
                        snippet = "Open-source, low-memory Android AI chat client",
                    ),
                    SearchSource(
                        url = "https://developer.android.com/develop/ui/compose",
                        title = "Jetpack Compose",
                        snippet = "Modern toolkit for building native Android UI",
                    ),
                ),
                active = false,
            ),
        )
        delay(120)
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
