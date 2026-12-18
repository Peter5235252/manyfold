package io.github.peter5235252.manyfold.ui

import android.app.Application
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Conversation
import io.github.peter5235252.manyfold.data.ConversationStore
import io.github.peter5235252.manyfold.data.DesktopClient
import io.github.peter5235252.manyfold.data.DesktopException
import io.github.peter5235252.manyfold.data.DesktopExecResult
import io.github.peter5235252.manyfold.data.DesktopPairingCodec
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.SettingsStore
import io.github.peter5235252.manyfold.data.SystemPrompt
import io.github.peter5235252.manyfold.data.provider.LocalEndpoint
import io.github.peter5235252.manyfold.data.provider.ProviderEvent
import io.github.peter5235252.manyfold.data.provider.ProviderException
import io.github.peter5235252.manyfold.data.provider.ProviderRegistry
import io.github.peter5235252.manyfold.data.provider.ProviderRequest
import io.github.peter5235252.manyfold.ui.chat.ContentBlock
import io.github.peter5235252.manyfold.ui.chat.isDesktopExec
import io.github.peter5235252.manyfold.ui.chat.parseContentBlocks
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
import java.time.ZonedDateTime
import java.util.UUID

enum class Screen { CHAT, SETTINGS, DESKTOP }

enum class CommandState { PENDING, RUNNING, DONE, FAILED, CANCELLED }

@Immutable
data class PendingCommand(
    val id: String,
    val conversationId: String,
    val messageId: String,
    val command: String,
    val state: CommandState = CommandState.PENDING,
    val exitCode: Int? = null,
    val error: String? = null,
)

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
    val showQrScanner: Boolean = false,
    val settingsError: String? = null,
    val settingsNotice: String? = null,
    // Paired desktop bridge
    val desktopName: String? = null,
    val desktopUrl: String? = null,
    val desktopToolsEnabled: Boolean = false,
    val desktopBusy: Boolean = false,
    val desktopError: String? = null,
    val desktopNotice: String? = null,
    val pendingCommands: List<PendingCommand> = emptyList(),
    val webSearchEnabled: Boolean = true,
) {
    val activeConversation: Conversation?
        get() = conversations.firstOrNull { it.id == activeId }

    val selectedModel: ModelSpec
        get() = ModelCatalog.byId(selectedModelId)
}

/**
 * Owns chat state, the single active generation, provider settings and the
 * paired desktop tool loop. No DI framework or database is needed for this
 * scope, which keeps cold start and memory low on 2 GB phones.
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
            desktopName = settings.desktopName,
            desktopUrl = settings.desktopUrl,
            desktopToolsEnabled = settings.desktopName != null && settings.desktopToolsEnabled,
            webSearchEnabled = settings.webSearchEnabled,
        ),
    )
    val ui: StateFlow<ChatUiState> = _ui.asStateFlow()

    /** High-frequency streaming text, observed only by the streaming message leaf. */
    val streamingText = StreamingTextState()

    /** Serializes conversation file writes so a stale snapshot cannot win a race. */
    private val storageDispatcher = Dispatchers.IO.limitedParallelism(1)

    private var streamJob: Job? = null

    init {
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

    // ---- Composer, model picker and navigation ---------------------------

    fun onComposerChange(text: String) {
        _ui.update { it.copy(composerText = text) }
    }

    fun onSelectModel(modelId: String) {
        val model = ModelCatalog.byId(modelId)
        settings.selectedModelId = model.id
        _ui.update { it.copy(selectedModelId = model.id, showModelPicker = false, banner = null) }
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
                showQrScanner = false,
                banner = null,
                settingsError = null,
                settingsNotice = null,
                desktopError = null,
                desktopNotice = null,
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

    fun openDesktop() {
        _ui.update {
            it.copy(
                screen = Screen.DESKTOP,
                showQrScanner = false,
                desktopError = null,
                desktopNotice = null,
                desktopBusy = false,
            )
        }
    }

    fun closeDesktop() {
        _ui.update {
            it.copy(
                screen = Screen.SETTINGS,
                showQrScanner = false,
                desktopError = null,
                desktopNotice = null,
                desktopBusy = false,
            )
        }
    }

    // ---- Conversations ----------------------------------------------------

    fun onNewChat() {
        cancelActiveStream()
        cancelPendingCommands()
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
        cancelPendingCommands()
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
                pendingCommands = state.pendingCommands.filterNot { it.conversationId == conversationId },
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
        val setupProblem = state.setupHint(model)
        if (setupProblem != null) {
            _ui.update { it.copy(banner = setupProblem) }
            return
        }

        cancelPendingCommands()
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
        val requestMessages = trimForRequest((existing?.messages ?: emptyList()) + userMessage)
        val systemPrompt = systemPromptFor(model)
        val webSearchActive = state.webSearchEnabled && webSearchSupported(model)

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
        persistAsync()

        streamingText.reset()
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            runGeneration(
                conversationId = conversationId,
                assistantId = assistantId,
                model = model,
                messages = requestMessages,
                systemPrompt = systemPrompt,
                webSearchEnabled = webSearchActive,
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
        systemPrompt: String,
        webSearchEnabled: Boolean,
    ) {
        val thisJob = currentCoroutineContext()[Job]
        val content = StringBuilder()
        val reasoning = StringBuilder()
        val searchQueries = LinkedHashSet<String>()
        val searchSources = LinkedHashMap<String, SearchSource>()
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
                    systemPrompt = systemPrompt,
                    webSearchEnabled = webSearchEnabled,
                )
                providerRequest to ProviderRegistry.forProvider(model.provider)
            }

            chatProvider.stream(request).collect { event ->
                when (event) {
                    is ProviderEvent.TextDelta -> content.append(event.text)
                    is ProviderEvent.ReasoningDelta -> reasoning.append(event.text)
                    is ProviderEvent.Search -> {
                        // Search events are infrequent; update immediately so the
                        // "Searching the web…" card and sources appear live.
                        event.queries.forEach { query ->
                            query.trim().takeIf { it.isNotEmpty() }?.let { searchQueries += it }
                        }
                        event.sources.forEach { source ->
                            if (source.url.isNotBlank()) {
                                val existing = searchSources[source.url]
                                searchSources[source.url] = if (existing == null) {
                                    source
                                } else {
                                    existing.copy(
                                        title = existing.title.ifBlank { source.title },
                                        snippet = existing.snippet.ifBlank { source.snippet },
                                    )
                                }
                            }
                        }
                        streamingText.searching = event.active
                        streamingText.searchQueries = searchQueries.toList()
                        streamingText.searchSources = searchSources.values.toList()
                    }
                    ProviderEvent.Done -> Unit
                }
                // Recomposition is throttled to ~20 fps. Writes go to
                // StreamingTextState so only the streaming leaf is invalidated.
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
                allowDesktopCommands = _ui.value.desktopToolsEnabled && _ui.value.desktopName != null,
                searchQueries = searchQueries.toList(),
                searchSources = searchSources.values.toList(),
            )
            if (streamJob === thisJob) streamingText.reset()
        }
    }

    /**
     * Commits the final assistant message once, persists it, and turns any
     * desktop-exec block into an approval card. Never called per token.
     */
    private fun finishAssistantMessage(
        conversationId: String,
        assistantId: String,
        content: String,
        reasoning: String,
        isError: Boolean,
        banner: String?,
        job: Job?,
        allowDesktopCommands: Boolean,
        searchQueries: List<String>,
        searchSources: List<SearchSource>,
    ) {
        val now = System.currentTimeMillis()
        val desktopReady = allowDesktopCommands && !isError &&
            _ui.value.desktopToolsEnabled && _ui.value.desktopName != null
        val newCommands = if (desktopReady) extractDesktopCommands(content) else emptyList()
        var didUpdateConversation = false
        _ui.update { state ->
            val isCurrent = job != null && streamJob === job
            val updatedConversations = state.conversations.map { conversation ->
                if (conversation.id != conversationId) return@map conversation
                val updatedMessages = conversation.messages.mapNotNull { message ->
                    if (message.id != assistantId) return@mapNotNull message
                    if (!isError && content.isEmpty() && reasoning.isEmpty()) {
                        return@mapNotNull null
                    }
                    message.copy(
                        content = content,
                        reasoning = reasoning,
                        isError = isError,
                        searchQueries = searchQueries,
                        sources = searchSources,
                    )
                }
                didUpdateConversation = true
                conversation.copy(messages = updatedMessages, updatedAt = now)
            }
            val added = newCommands.map { command ->
                PendingCommand(
                    id = UUID.randomUUID().toString(),
                    conversationId = conversationId,
                    messageId = assistantId,
                    command = command,
                )
            }
            state.copy(
                conversations = updatedConversations,
                isStreaming = if (isCurrent) false else state.isStreaming,
                banner = banner ?: state.banner,
                pendingCommands = if (added.isEmpty()) state.pendingCommands else (state.pendingCommands + added).takeLast(30),
            )
        }
        if (didUpdateConversation) persistAsync()
    }

    // ---- Desktop command approval and continuation -----------------------

    private fun extractDesktopCommands(content: String): List<String> =
        parseContentBlocks(content)
            .filterIsInstance<ContentBlock.Code>()
            .filter { it.isDesktopExec() }
            .map { block -> block.code.trim().let { if (it.startsWith("$ ")) it.removePrefix("$ ").trim() else it } }
            .filter { it.isNotEmpty() && it.length <= MAX_COMMAND_CHARS }
            .take(2)

    fun approveCommand(commandId: String) {
        val state = _ui.value
        val command = state.pendingCommands.firstOrNull {
            it.id == commandId && (it.state == CommandState.PENDING || it.state == CommandState.FAILED)
        } ?: return
        if (state.isStreaming || state.desktopBusy || command.conversationId != state.activeId) return
        if (state.desktopName == null) {
            updateCommand(commandId) { it.copy(state = CommandState.FAILED, error = "Pair a desktop first.") }
            return
        }
        updateCommand(commandId) { it.copy(state = CommandState.RUNNING, error = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val pairing = settings.desktopPairing()
                if (pairing == null) {
                    Result.failure(DesktopException("Desktop is not paired."))
                } else {
                    runCatching { DesktopClient.exec(pairing, command.command) }
                }
            }
            outcome.onFailure { error ->
                updateCommand(commandId) {
                    it.copy(
                        state = CommandState.FAILED,
                        error = (error as? DesktopException)?.message ?: "Could not run the command.",
                    )
                }
            }.onSuccess { exec ->
                updateCommand(commandId) {
                    it.copy(state = CommandState.DONE, exitCode = exec.exitCode, error = null)
                }
                startToolContinuation(command, exec)
            }
        }
    }

    fun cancelCommand(commandId: String) {
        updateCommand(commandId) {
            if (it.state == CommandState.PENDING || it.state == CommandState.FAILED) {
                it.copy(state = CommandState.CANCELLED)
            } else {
                it
            }
        }
    }

    private fun updateCommand(commandId: String, transform: (PendingCommand) -> PendingCommand) {
        _ui.update { state ->
            if (state.pendingCommands.none { it.id == commandId }) return@update state
            state.copy(
                pendingCommands = state.pendingCommands.map {
                    if (it.id == commandId) transform(it) else it
                },
            )
        }
    }

    private fun cancelPendingCommands(conversationId: String? = null) {
        _ui.update { state ->
            var changed = false
            val updated = state.pendingCommands.map { command ->
                if (command.state == CommandState.PENDING &&
                    (conversationId == null || command.conversationId == conversationId)
                ) {
                    changed = true
                    command.copy(state = CommandState.CANCELLED)
                } else {
                    command
                }
            }
            if (changed) state.copy(pendingCommands = updated) else state
        }
    }

    private fun startToolContinuation(command: PendingCommand, exec: DesktopExecResult) {
        val state = _ui.value
        val conversation = state.conversations.firstOrNull { it.id == command.conversationId } ?: return
        val model = state.selectedModel
        val now = System.currentTimeMillis()
        val toolMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = Role.TOOL,
            content = exec.output,
            modelId = model.id,
            createdAt = now,
            toolName = "desktop-exec",
            exitCode = exec.exitCode,
        )
        val assistantId = UUID.randomUUID().toString()
        val placeholder = ChatMessage(
            id = assistantId,
            role = Role.ASSISTANT,
            content = "",
            modelId = model.id,
            createdAt = now + 1,
        )
        val updatedConversation = conversation.copy(
            modelId = model.id,
            messages = conversation.messages + toolMessage + placeholder,
            updatedAt = now,
        )
        val updatedConversations = state.conversations.map {
            if (it.id == conversation.id) updatedConversation else it
        }
        val requestMessages = trimForRequest(updatedConversation.messages.dropLast(1))
        val systemPrompt = systemPromptFor(model)
        val webSearchActive = _ui.value.webSearchEnabled && webSearchSupported(model)

        _ui.update {
            it.copy(
                conversations = updatedConversations,
                isStreaming = true,
                banner = null,
            )
        }
        persistAsync()
        streamingText.reset()
        streamJob?.cancel()
        streamJob = viewModelScope.launch {
            runGeneration(
                conversationId = conversation.id,
                assistantId = assistantId,
                model = model,
                messages = requestMessages,
                systemPrompt = systemPrompt,
                webSearchEnabled = webSearchActive,
            )
        }
    }

    /**
     * System prompt for every request: current date/time first, then optional
     * web-search and desktop-tool instructions. Built fresh per generation so
     * the clock and toggles are always current.
     */
    private fun systemPromptFor(model: ModelSpec): String {
        val state = _ui.value
        return SystemPrompt.build(
            now = ZonedDateTime.now(),
            webSearchEnabled = state.webSearchEnabled && webSearchSupported(model),
            desktopEnabled = state.desktopToolsEnabled && state.desktopName != null,
            desktopName = state.desktopName,
        )
    }

    private fun webSearchSupported(model: ModelSpec): Boolean = when (model.provider) {
        ProviderId.OPENAI, ProviderId.ANTHROPIC, ProviderId.GEMINI, ProviderId.DEMO -> true
        ProviderId.DEEPSEEK -> model.id == "deepseek-flash"
        ProviderId.LOCAL -> false
    }

    fun setWebSearchEnabled(enabled: Boolean) {
        settings.webSearchEnabled = enabled
        _ui.update { it.copy(webSearchEnabled = enabled) }
    }

    // ---- Desktop pairing and settings ------------------------------------

    fun onShowQrScanner(show: Boolean) {
        _ui.update {
            it.copy(
                showQrScanner = show,
                screen = if (show) Screen.DESKTOP else it.screen,
                desktopError = null,
                desktopNotice = null,
            )
        }
    }

    /** Called by the QR scanner and by the manyfold://pair deep link. */
    fun pairDesktopFromQr(raw: String) {
        if (_ui.value.desktopBusy) return
        _ui.update {
            it.copy(
                screen = Screen.DESKTOP,
                showQrScanner = false,
                desktopBusy = true,
                desktopError = null,
                desktopNotice = null,
            )
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = DesktopPairingCodec.parse(raw)
                    val deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .ifBlank { "Android" }
                    val pairing = DesktopClient.pair(payload, deviceName)
                    if (!settings.saveDesktopPairing(pairing)) {
                        throw DesktopException("Could not save the pairing securely.")
                    }
                    pairing
                }
            }
            outcome.onSuccess { pairing ->
                _ui.update {
                    it.copy(
                        desktopBusy = false,
                        desktopName = pairing.name,
                        desktopUrl = pairing.urls.firstOrNull(),
                        desktopToolsEnabled = settings.desktopToolsEnabled,
                        desktopError = null,
                        desktopNotice = "Paired with ${pairing.name}.",
                    )
                }
            }.onFailure { error ->
                _ui.update {
                    it.copy(
                        desktopBusy = false,
                        desktopError = (error as? DesktopException)?.message
                            ?: "Pairing failed. Check the QR code and try again.",
                    )
                }
            }
        }
    }

    fun setDesktopToolsEnabled(enabled: Boolean) {
        if (enabled && _ui.value.desktopName == null) {
            _ui.update { it.copy(desktopError = "Pair a desktop first.") }
            return
        }
        settings.desktopToolsEnabled = enabled
        if (!enabled) cancelPendingCommands()
        _ui.update {
            it.copy(
                desktopToolsEnabled = enabled,
                desktopError = null,
                desktopNotice = null,
            )
        }
    }

    fun testDesktopConnection() {
        if (_ui.value.desktopBusy) return
        _ui.update { it.copy(desktopBusy = true, desktopError = null, desktopNotice = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val pairing = settings.desktopPairing()
                if (pairing == null) {
                    Result.failure(DesktopException("Desktop is not paired."))
                } else {
                    runCatching { DesktopClient.health(pairing) }
                }
            }
            _ui.update { state ->
                outcome.fold(
                    onSuccess = {
                        state.copy(desktopBusy = false, desktopNotice = "Connected to ${state.desktopName ?: "desktop"}.")
                    },
                    onFailure = { error ->
                        state.copy(
                            desktopBusy = false,
                            desktopError = (error as? DesktopException)?.message ?: "Could not reach the desktop.",
                        )
                    },
                )
            }
        }
    }

    fun forgetDesktop() {
        settings.clearDesktopPairing()
        cancelPendingCommands()
        _ui.update {
            it.copy(
                desktopName = null,
                desktopUrl = null,
                desktopToolsEnabled = false,
                desktopBusy = false,
                desktopError = null,
                desktopNotice = "Desktop forgotten.",
            )
        }
    }

    fun clearDesktopMessages() {
        _ui.update { it.copy(desktopError = null, desktopNotice = null) }
    }

    // ---- Provider settings ------------------------------------------------

    fun saveKey(provider: ProviderId, value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            _ui.update { it.copy(settingsError = "Enter a key.") }
            return false
        }
        if (!settings.saveSecret(provider, trimmed)) {
            _ui.update { it.copy(settingsError = "Could not encrypt the key.") }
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
            _ui.update { it.copy(settingsError = "Could not encrypt the token.") }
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

    // ---- Persistence and helpers -----------------------------------------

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
        const val MAX_COMMAND_CHARS = 2000
    }
}
