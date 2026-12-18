package io.github.peter5235252.manyfold.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lightweight JSON persistence for v0.1. It avoids Room/SQLite startup and
 * dependency overhead on 2 GB devices. Encrypted storage (SQLCipher) and
 * branching are planned for the storage milestone.
 */
class ConversationStore(context: Context) {

    private val file = File(context.filesDir, "conversations.json")
    private val tempFile = File(context.filesDir, "conversations.json.tmp")

    fun load(): List<Conversation> = runCatching {
        if (!file.exists()) return emptyList()
        val root = JSONObject(file.readText())
        val array = root.optJSONArray("conversations") ?: return emptyList()
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                parseConversation(obj)?.let(::add)
            }
        }.sortedByDescending { it.updatedAt }.take(MAX_CONVERSATIONS)
    }.getOrDefault(emptyList())

    fun save(conversations: List<Conversation>) {
        val trimmed = conversations
            .sortedByDescending { it.updatedAt }
            .take(MAX_CONVERSATIONS)
            .map { conversation ->
                // Never persist an empty streaming placeholder.
                conversation.copy(
                    messages = conversation.messages.filterNot {
                        it.role == Role.ASSISTANT && it.content.isEmpty() && it.reasoning.isEmpty()
                    },
                )
            }
            .filter { it.messages.isNotEmpty() }

        val root = JSONObject().put("version", 1).put(
            "conversations",
            JSONArray().apply { trimmed.forEach { put(it.toJson()) } },
        )
        try {
            tempFile.writeText(root.toString())
            if (!tempFile.renameTo(file)) {
                file.writeText(root.toString())
                tempFile.delete()
            }
        } catch (_: Exception) {
            // Best-effort persistence: keep the in-memory chats usable if disk is full.
        }
    }

    private fun Conversation.toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("modelId", modelId)
        .put("updatedAt", updatedAt)
        .put(
            "messages",
            JSONArray().apply {
                messages.forEach { message ->
                    put(
                        JSONObject()
                            .put("id", message.id)
                            .put("role", message.role.name)
                            .put("content", message.content)
                            .put("reasoning", message.reasoning)
                            .put("modelId", message.modelId)
                            .put("createdAt", message.createdAt)
                            .put("isError", message.isError)
                            .put("toolName", message.toolName ?: JSONObject.NULL)
                            .put("exitCode", message.exitCode ?: JSONObject.NULL)
                            .put("searchQueries", JSONArray(message.searchQueries))
                            .put(
                                "sources",
                                JSONArray().apply {
                                    message.sources.forEach { source ->
                                        put(
                                            JSONObject()
                                                .put("url", source.url)
                                                .put("title", source.title)
                                                .put("snippet", source.snippet),
                                        )
                                    }
                                },
                            ),
                    )
                }
            },
        )

    private fun parseConversation(obj: JSONObject): Conversation? {
        val id = obj.optText("id").takeIf { it.isNotBlank() } ?: return null
        val messagesArray = obj.optJSONArray("messages") ?: JSONArray()
        val messages = buildList {
            for (i in 0 until messagesArray.length()) {
                val m = messagesArray.optJSONObject(i) ?: continue
                val legacyRole = m.optText("role")
                val role = when (legacyRole) {
                    "TOOL" -> Role.TOOL
                    "ASSISTANT" -> Role.ASSISTANT
                    else -> Role.USER // USER and any unknown legacy value
                }
                // Old builds appended the literal text "null" for JSON null
                // stream fields (notably DeepSeek). Clean saved messages once
                // on load; new streams are fixed at the parser.
                val content = sanitizeLegacyNullSpam(m.optText("content"))
                val reasoning = sanitizeLegacyNullSpam(m.optText("reasoning"))
                if (role == Role.ASSISTANT && content.isEmpty() && reasoning.isEmpty()) continue
                add(
                    ChatMessage(
                        id = m.optText("id").ifBlank { "${id}_$i" },
                        role = role,
                        content = content,
                        reasoning = reasoning,
                        modelId = m.optText("modelId"),
                        createdAt = m.optLong("createdAt", 0L),
                        isError = m.optBoolean("isError", false),
                        toolName = m.optText("toolName").takeIf { it.isNotBlank() },
                        exitCode = if (m.isNull("exitCode")) null else m.optInt("exitCode"),
                        searchQueries = m.optJSONArray("searchQueries")?.let { array ->
                            buildList {
                                for (q in 0 until array.length()) {
                                    val value = if (array.isNull(q)) "" else array.optString(q)
                                    if (value.isNotBlank()) add(value)
                                }
                            }
                        }.orEmpty(),
                        sources = m.optJSONArray("sources")?.let { array ->
                            buildList {
                                for (q in 0 until array.length()) {
                                    val obj = array.optJSONObject(q) ?: continue
                                    val url = obj.optText("url")
                                    if (url.isBlank()) continue
                                    add(
                                        SearchSource(
                                            url = url,
                                            title = obj.optText("title"),
                                            snippet = obj.optText("snippet"),
                                        ),
                                    )
                                }
                            }
                        }.orEmpty(),
                    ),
                )
            }
        }
        if (messages.isEmpty()) return null
        return Conversation(
            id = id,
            title = obj.optText("title").ifBlank { "Untitled" },
            modelId = obj.optText("modelId").ifBlank { ModelCatalog.DEFAULT_MODEL_ID },
            messages = messages,
            updatedAt = obj.optLong("updatedAt", 0L),
        )
    }

    private companion object {
        const val MAX_CONVERSATIONS = 40
    }
}
