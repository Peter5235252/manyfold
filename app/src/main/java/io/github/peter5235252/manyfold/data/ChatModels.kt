package io.github.peter5235252.manyfold.data

import androidx.compose.runtime.Immutable

enum class Role { USER, ASSISTANT, TOOL }

@Immutable
data class SearchSource(
    val url: String,
    val title: String = "",
    val snippet: String = "",
)

enum class AttachmentKind { IMAGE, PDF, OFFICE, TEXT, GITHUB }

@Immutable
data class Attachment(
    val id: String,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val kind: AttachmentKind,
    /** App-private copy or extracted-text file used when building requests. */
    val localPath: String,
    /** Optional small preview image (PDF first page). */
    val previewPath: String? = null,
    val pageCount: Int? = null,
)

@Immutable
data class ToolCall(
    val id: String,
    val name: String,
    /** JSON object string of the model-supplied arguments. */
    val arguments: String,
)

@Immutable
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val reasoning: String = "",
    val modelId: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
    /** For Role.TOOL: the name of the tool that produced this message. */
    val toolName: String? = null,
    /** For Role.TOOL: process exit code, if applicable (desktop shell). */
    val exitCode: Int? = null,
    /** For Role.TOOL: the provider tool-call id this result belongs to. */
    val toolCallId: String? = null,
    /** Client tool calls requested by an assistant turn. */
    val toolCalls: List<ToolCall> = emptyList(),
    /** User attachments included with this message. */
    val attachments: List<Attachment> = emptyList(),
    /** Server-side web-search queries used while producing this reply. */
    val searchQueries: List<String> = emptyList(),
    /** Web sources collected from search results and citations. */
    val sources: List<SearchSource> = emptyList(),
)

@Immutable
data class Conversation(
    val id: String,
    val title: String,
    val modelId: String,
    val messages: List<ChatMessage>,
    val updatedAt: Long,
)

/**
 * Formats a message for a model request. Assistant turns stay assistant turns;
 * everything else (including local tool results) is user-side context.
 */
fun ChatMessage.providerContent(): String =
    if (role == Role.TOOL) {
        val label = toolName ?: "desktop-exec"
        "Result of `$label` on the user's desktop (exit code ${exitCode ?: "unknown"}):\n$content"
    } else {
        content
    }

private val LEADING_NULL_SPAM = Regex("^(?:null){2,}")
private val TRAILING_NULL_SPAM = Regex("(?:null){2,}$")

/**
 * Removes runs of literal "null" text injected at the edges of saved replies by
 * builds before the null-safe stream parser. Only boundary runs of two or more
 * are touched, so ordinary text containing the word "null" is preserved.
 */
fun sanitizeLegacyNullSpam(text: String): String {
    if (text.isEmpty() || !text.contains("null")) return text
    return text.replace(LEADING_NULL_SPAM, "").replace(TRAILING_NULL_SPAM, "")
}
