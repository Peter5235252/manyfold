package io.github.peter5235252.manyfold.data

import androidx.compose.runtime.Immutable

enum class Role { USER, ASSISTANT }

@Immutable
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String,
    val reasoning: String = "",
    val modelId: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
)

@Immutable
data class Conversation(
    val id: String,
    val title: String,
    val modelId: String,
    val messages: List<ChatMessage>,
    val updatedAt: Long,
)
