package io.github.peter5235252.manyfold.data

import androidx.compose.runtime.Immutable

enum class Role { USER, ASSISTANT, TOOL }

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
    /** For Role.TOOL: process exit code, if applicable. */
    val exitCode: Int? = null,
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
