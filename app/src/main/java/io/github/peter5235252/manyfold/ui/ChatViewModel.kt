package io.github.peter5235252.manyfold.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Conversation
import io.github.peter5235252.manyfold.data.ConversationStore
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SettingsStore
import io.github.peter5235252.manyfold.data.SetupKind
import io.github.peter5235252.manyfold.data.provider.LocalEndpoint
import io.github.peter5235252.manyfold.data.provider.ProviderEvent
import io.github.peter5235252.manyfold.data.provider.ProviderException
import io.github.peter5235252.manyfold.data.provider.ProviderRegistry
import io.github.peter5235252.manyfold.data.provider.ProviderRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Screen { CHAT, SETTINGS }

@Immutable
data class ChatUiState(
    val screen: Screen = Screen.CHAT,
    val conversations: List<Conversation> = emptyList(),
    val activeId: String? = null,
    val selectedModelId: String = ModelCatalog.DEFAULT_MODEL_ID,
    val composerText: String = "",
    val isStreaming: Boolean = false,
    val banner: String? = null,
    val configuredProviders: Set<ProviderId> = setOf(ProviderId.DEMO),
    val localBaseUrl: String = "",
    val localModel: String = SettingsStore.DEFAULT_LOCAL_MODEL,
    val showModelPicker: Boolean = false,
    val showHistory: Boolean = false,
    val settingsError: String? = null,
    val settingsNotice: String? = null,
) {
    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeId }

    val selectedModel: ModelSpec
        get() = ModelCatalog.byId(selectedModelId)

    val selectedModelReady: Boolean
        get() = when (selectedModel.setup) {
            SetupKind.NONE -> true
            SetupKind.LOCAL_SERVER -> localBaseUrl.isNotBlank()
            SetupKind.CLOUD_KEY -> selectedModel.provider in configuredProviders
        }
}

/**
 * Owns all chat state and the single active generation. It is deliberately a
 * plain AndroidViewModel with manual wiring: no DI framework and no navigation
 * library means a smaller APK and a shorter cold start on 2 GB devices.
 */
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    private val settings = SettingsStore(application)
    private val store = ConversationStore(application)

    private val _ui = MutableStateFlow(
        ChatUiState(
            selectedModelId = settings.selectedModelId,
            configuredProviders = settings.configuredProviders(),
            localBaseUrl = settings.localBaseUrl,
            localModel = settings.localModel,
        ),
    )
    val ui: StateFlow<ChatUiState> = _ui.asStateFlow()

    /** High-frequency streaming text, observed only by the streaming message leaf. */
    val streamingText = StreamingTextState()

    /** Serializes conversation file writes so a stale snapshot cannot win a race. */
    private val storageDispatcher = Dispatchers.IO.limitedParallelism(1)

    private var streamJob: Job? = null

    init {
        // File I/O never runs on the main thread, even for this small JSON file.
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { store.load() }.getOrDefault(emptyList())
            }
            if (loaded.isNotEmpty()) {
                _ui.update { state ->
                    if (state.conversations.isEmpty()) {
                        state.copy(conversations = loaded, activeId = loaded.first().id)
                    } else {
                        state
                    }
                }
            }
        }
    }

    // ---- Composer and model selection -------------------------------------

    fun onComposerChange(text: String) {
        _ui.update { it.copy(composerText = text) }
    }

    fun onSelectModel(modelId: String) {
        val model = ModelCatalog.byId(modelId)
        settings.selectedModelId = model.id
        _ui.update {
            it.copy(
                selectedModelId = model.id,
                showModelPicker = false,
                banner = null,
            )
        }
    }

    fun onShowModelPicker(show: Boolean) {
        _ui.update { it.copy(showModelPicker = show) }
    }

    fun onShowHistory(show: Boolean) {
        _ui.update { it.copy(showHistory = show) }
    }

    fun dismissBanner() {
        _ui.update { it.copy(banner = null) }
    }

    fun openSettings() {
        _ui.update {
            it.copy(
                screen = Screen.SETTINGS,
                showModelPicker = false,
                showHistory = false,
                banner = null,
                settingsError = null,
                settingsNotice = null,
            )
        }
    }

    fun closeSettings() {
        _ui.update {
            it.copy(
                screen = Screen.CHAT,
                settingsError = null,
                settingsNotice = null,
                configuredProviders = settings.configuredProviders(),
                localBaseUrl = settings.localBaseUrl,
                localModel = settings.localModel,
            )
        }
    }

    // ---- Conversations ----------------------------------------------------

    fun onNewChat() {
        cancelActiveStream()
        _ui.update {
            it.copy(
                activeId = null,
                composerText = "",
                isStreaming = false,
                banner = null,
                showHistory = false,
                showModelPicker = false,
            )
        }
    }

    fun onOpenConversation(conversationId: String) {
        if (_ui.value.activeId == conversationId) {
            _ui.update { it.copy(showHistory = false) }
            return
        }
        cancelActiveStream()
        _ui.update {
            it.copy(
                activeId = conversationId,
                isStreaming = false,
                banner = null,
                showHistory = false,
            )
        }
    }

    fun onDeleteConversation(conversationId: String) {
        if (_ui.value.activeId == conversationId) cancelActiveStream()
        _ui.update { state ->
            val remaining = state.conversations.filterNot { it.id == conversationId }
            state.copy(
                conversations = remaining,
                activeId = if (state.activeId == conversationId) null else state.activeId,
                isStreaming = if (state.activeId == conversationId) false else state.isStreaming,
            )
        }
        persistAsync()
    }

    // ---- Sending and streaming -------------------------------------------

    fun onSend() {
        val state = _ui.value
        if (state.isStreaming) return
        val prompt = state.composerText.trim()
        if (prompt.isEmpty()) return

        val model = state.selectedModel
        val setupProblem = setupProblem(model, state)
        if (setupProblem != null) {
            _ui.update { it.copy(banner = setupProblem) }
            return
        }

        val now = System.currentTimeMillis()
        val assistantId = UUID.randomUUID().toString()
        val userMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = Role.USER,
            content = prompt,
            createdAt = now,
        )
        val placeholder = ChatMessage(
            id = assistantId,
            role = Role.ASSISTANT,
            content = "",
            modelId = model.id,
            createdAt = now + 1,
        )

        val existing = state.activeConversation
        val conversationId = existing?.id ?: UUID.randomUUID().toString()
        val updatedConversation = if (existing != null) {
            existing.copy(
                title = if (existing.messages.isEmpty()) titleFrom(prompt) else existing.title,
                modelId = model.id,
                messages = existing.messages + userMessage + placeholder,
                updatedAt = now,
            )
        } else {
            Conversation(
                id = conversationId,
                title = titleFrom(prompt),
                modelId = model.id,
                messages = listOf(userMessage, placeholder),
                updatedAt = now,
            )
        }
        val updatedConversations = if (existing != null) {
            state.conversations.map { if (it.id == conversationId) updatedConversation else it }
        } else {
            listOf(updatedConversation) + state.conversations
        }
        val requestMessages = trimForRequest(
            (existing?.messages ?: emptyList()) + userMessage,
        )

        _ui.update {
            it.copy(
                conversations = updatedConversations,
                activeId = conversationId,
                composerText = "",
                isStreaming = true,
                banner = null,
                selectedModelId = model.id,
            )
        }
        // Save the user's message immediately; empty assistant placeholders are
        // filtered by ConversationStore until real output arrives.
        persistAsync()

        streamingText.reset()
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            runGeneration(
                conversationId = conversationId,
                assistantId = assistantId,
                model = model,
                messages = requestMessages,
            )
        }
    }

    fun onStop() {
        val job = streamJob
        streamJob = null
        job?.cancel()
        _ui.update { it.copy(isStreaming = false) }
    }

    private fun cancelActiveStream() {
        val job = streamJob
        streamJob = null
        job?.cancel()
    }

    private suspend fun runGeneration(
        conversationId: String,
        assistantId: String,
        model: ModelSpec,
        messages: List<ChatMessage>,
    ) {
        val thisJob = currentCoroutineContext()[Job]
        val content = StringBuilder()
        val reasoning = StringBuilder()
        var failure: String? = null
        var lastUiFlush = 0L

        try {
            // Keystore decryption and OkHttp client initialization happen on IO.
            val (request, chatProvider) = withContext(Dispatchers.IO) {
                val providerRequest = ProviderRequest(
                    model = model,
                    messages = messages,
                    apiKey = settings.secret(model.provider),
                    localBaseUrl = settings.localBaseUrl,
                    localModel = settings.localModel,
                )
                providerRequest to ProviderRegistry.forProvider(model.provider)
            }

            chatProvider.stream(request).collect { event ->
                when (event) {
                    is ProviderEvent.TextDelta -> content.append(event.text)
                    is ProviderEvent.ReasoningDelta -> reasoning.append(event.text)
                    ProviderEvent.Done -> Unit
                }
                // Recomposition is throttled to ~20 fps: fast enough to feel live
                // on a 60 Hz screen, cheap enough for a 2 GB phone. Writes go to
                // StreamingTextState so only the streaming message leaf is
                // invalidated, never the whole conversation list or composer.
                val now = SystemClock.elapsedRealtime()
                if (now - lastUiFlush >= UI_FLUSH_INTERVAL_MS) {
                    lastUiFlush = now
                    streamingText.content = content.toString()
                    streamingText.reasoning = reasoning.toString()
                }
            }
        } catch (cancelled: CancellationException) {
            // Stop button / new chat / switching chats: keep partial output.
        } catch (error: Throwable) {
            failure = when (error) {
                is ProviderException -> error.message ?: "The provider returned an error."
                else -> friendlyError(error)
            }
        } finally {
            val finalError = failure
            val text = content.toString()
            val thought = reasoning.toString()
            val display: String
            val banner: String?
            if (finalError == null) {
                display = text
                banner = null
            } else {
                val failedWithNoText = text.isEmpty()
                display = if (failedWithNoText) {
                    "Couldn't complete this reply.\n$finalError"
                } else {
                    "$text\n\n[Stream stopped: $finalError]"
                }
                banner = if (failedWithNoText) null else finalError
            }
            finishAssistantMessage(
                conversationId = conversationId,
                assistantId = assistantId,
                content = display,
                reasoning = thought,
                isError = finalError != null,
                banner = banner,
                job = thisJob,
            )
            // Release the streaming buffers once the settled message owns the text.
            if (streamJob === thisJob) streamingText.reset()
        }
    }

    /**
     * Commits the final assistant message in one state change and persists it.
     * Called once per reply, not per token.
     */
    private fun finishAssistantMessage(
        conversationId: String,
        assistantId: String,
        content: String,
        reasoning: String,
        isError: Boolean,
        banner: String?,
        job: Job?,
    ) {
        val now = System.currentTimeMillis()
        var didUpdateConversation = false
        _ui.update { state ->
            val isCurrent = job != null && streamJob === job
            val updatedConversations = state.conversations.map { conversation ->
                if (conversation.id != conversationId) return@map conversation
                val updatedMessages = conversation.messages.mapNotNull { message ->
                    if (message.id != assistantId) return@mapNotNull message
                    if (!isError && content.isEmpty() && reasoning.isEmpty()) {
                        return@mapNotNull null // stopped before any output arrived
                    }
                    message.copy(
                        content = content,
                        reasoning = reasoning,
                        isError = isError,
                    )
                }
                didUpdateConversation = true
                conversation.copy(messages = updatedMessages, updatedAt = now)
            }
            state.copy(
                conversations = updatedConversations,
                isStreaming = if (isCurrent) false else state.isStreaming,
                banner = banner ?: state.banner,
            )
        }
        if (didUpdateConversation) persistAsync()
    }

    private fun persistAsync() {
        val snapshot = _ui.value.conversations
        viewModelScope.launch(storageDispatcher) {
            try {
                store.save(snapshot)
            } catch (_: Exception) {
                // Best-effort persistence; the in-memory conversation stays usable.
            }
        }
    }

    // ---- Settings ---------------------------------------------------------

    fun saveKey(provider: ProviderId, value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            _ui.update { it.copy(settingsError = "Enter a key first.") }
            return false
        }
        val saved = settings.saveSecret(provider, trimmed)
        if (!saved) {
            _ui.update { it.copy(settingsError = "Could not encrypt the key with Android Keystore.") }
            return false
        }
        _ui.update {
            it.copy(
                configuredProviders = settings.configuredProviders(),
                settingsError = null,
                settingsNotice = "${ModelCatalog.provider(provider).name} key saved.",
            )
        }
        return true
    }

    fun clearKey(provider: ProviderId) {
        settings.clearSecret(provider)
        _ui.update {
            it.copy(
                configuredProviders = settings.configuredProviders(),
                settingsError = null,
                settingsNotice = "${ModelCatalog.provider(provider).name} key removed.",
            )
        }
    }

    fun saveLocalSettings(baseUrl: String, modelName: String, token: String?): Boolean {
        val trimmedUrl = baseUrl.trim()
        val validation = LocalEndpoint.validate(trimmedUrl)
        if (validation != null) {
            _ui.update { it.copy(settingsError = validation) }
            return false
        }
        val trimmedModel = modelName.trim().ifBlank { SettingsStore.DEFAULT_LOCAL_MODEL }
        if (!token.isNullOrBlank() && !settings.saveSecret(ProviderId.LOCAL, token)) {
            _ui.update { it.copy(settingsError = "Could not encrypt the server token with Android Keystore.") }
            return false
        }
        settings.localBaseUrl = trimmedUrl
        settings.localModel = trimmedModel
        _ui.update {
            it.copy(
                configuredProviders = settings.configuredProviders(),
                localBaseUrl = trimmedUrl,
                localModel = trimmedModel,
                settingsError = null,
                settingsNotice = "Local server saved.",
            )
        }
        return true
    }

    fun clearLocalServer() {
        settings.localBaseUrl = ""
        settings.clearSecret(ProviderId.LOCAL)
        _ui.update {
            it.copy(
                configuredProviders = settings.configuredProviders(),
                localBaseUrl = "",
                settingsError = null,
                settingsNotice = "Local server removed.",
            )
        }
    }

    fun clearSettingsMessages() {
        _ui.update { it.copy(settingsError = null, settingsNotice = null) }
    }

    // ---- Helpers ----------------------------------------------------------

    private fun setupProblem(model: ModelSpec, state: ChatUiState): String? = when (model.setup) {
        SetupKind.NONE -> null
        SetupKind.LOCAL_SERVER -> if (state.localBaseUrl.isBlank()) {
            "Set your local server URL in Settings to use ${model.displayName}."
        } else {
            null
        }
        SetupKind.CLOUD_KEY -> if (model.provider !in state.configuredProviders) {
            "Add your ${ModelCatalog.provider(model.provider).keyLabel} in Settings to use ${model.displayName}."
        } else {
            null
        }
    }

    private fun titleFrom(text: String): String {
        val singleLine = text.replace(Regex("\\s+"), " ").trim()
        return if (singleLine.length <= 44) singleLine else singleLine.take(43).trimEnd() + "…"
    }

    private fun trimForRequest(messages: List<ChatMessage>): List<ChatMessage> {
        val recent = messages.takeLast(MAX_CONTEXT_MESSAGES)
        val kept = ArrayDeque<ChatMessage>()
        var chars = 0
        for (message in recent.asReversed()) {
            val length = message.content.length
            if (kept.isNotEmpty() && chars + length > MAX_CONTEXT_CHARS) break
            kept.addFirst(message)
            chars += length
        }
        return kept.toList()
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is java.net.UnknownHostException -> "Network unavailable. Check your connection and try again."
        is java.net.SocketTimeoutException -> "The provider took too long to respond."
        is javax.net.ssl.SSLException -> "Secure connection failed. Check your network and try again."
        else -> "Something went wrong. Try again."
    }

    private companion object {
        const val UI_FLUSH_INTERVAL_MS = 50L
        const val MAX_CONTEXT_MESSAGES = 24
        const val MAX_CONTEXT_CHARS = 160_000
    }
}
