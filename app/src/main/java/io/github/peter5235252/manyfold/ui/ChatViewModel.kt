package io.github.peter5235252.manyfold.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.peter5235252.manyfold.data.Attachment
import io.github.peter5235252.manyfold.data.AttachmentException
import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.AttachmentStore
import io.github.peter5235252.manyfold.data.BuiltInTools
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.Conversation
import io.github.peter5235252.manyfold.data.ConversationStore
import io.github.peter5235252.manyfold.data.DesktopClient
import io.github.peter5235252.manyfold.data.DesktopException
import io.github.peter5235252.manyfold.data.DesktopExecResult
import io.github.peter5235252.manyfold.data.DesktopPairingCodec
import io.github.peter5235252.manyfold.data.GitHubClient
import io.github.peter5235252.manyfold.data.GitHubComment
import io.github.peter5235252.manyfold.data.GitHubException
import io.github.peter5235252.manyfold.data.GitHubIssue
import io.github.peter5235252.manyfold.data.GitHubRepo
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.data.SettingsStore
import io.github.peter5235252.manyfold.data.SystemPrompt
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.data.ToolOutcome
import io.github.peter5235252.manyfold.data.ToolSpec
import io.github.peter5235252.manyfold.data.optText
import io.github.peter5235252.manyfold.data.parseToolArguments
import io.github.peter5235252.manyfold.data.sanitizeToolHistory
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

enum class Screen { CHAT, SETTINGS, DESKTOP, GITHUB }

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
    /** Set for provider-native desktop_exec tool calls. */
    val toolCallId: String? = null,
    val toolName: String? = null,
) {
    val isNativeTool: Boolean get() = !toolCallId.isNullOrBlank()
}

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
    val reasoningEffort: String? = null,
    val showReasoningPicker: Boolean = false,
    // Attachments waiting to be sent
    val pendingAttachments: List<Attachment> = emptyList(),
    val attachmentBusy: Boolean = false,
    val attachmentNotice: String? = null,
    // GitHub read-first integration
    val toolsEnabled: Boolean = true,
    val githubConnected: Boolean = false,
    val githubLogin: String? = null,
    val githubName: String? = null,
    val githubToolsEnabled: Boolean = true,
    val githubBusy: Boolean = false,
    val githubLoading: Boolean = false,
    val githubError: String? = null,
    val githubNotice: String? = null,
    val githubRepos: List<GitHubRepo> = emptyList(),
    val githubSelectedRepo: GitHubRepo? = null,
    val githubReadme: String? = null,
    val githubIssues: List<GitHubIssue> = emptyList(),
    val githubPulls: List<GitHubIssue> = emptyList(),
    val githubDetail: GitHubIssue? = null,
    val githubDetailLoading: Boolean = false,
    val githubComments: List<GitHubComment> = emptyList(),
    val githubPullDiff: String? = null,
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
    private val attachmentStore = AttachmentStore(application)
    private val githubClient by lazy { GitHubClient() }
    private val builtInTools by lazy { BuiltInTools(githubClient) }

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
            reasoningEffort = settings.reasoningEffort(settings.selectedModelId),
            toolsEnabled = settings.toolsEnabled,
            githubConnected = settings.githubConnected,
            githubLogin = settings.githubLogin,
            githubName = settings.githubName,
            githubToolsEnabled = settings.githubToolsEnabled,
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
        _ui.update {
            it.copy(
                selectedModelId = model.id,
                reasoningEffort = settings.reasoningEffort(model.id),
                showModelPicker = false,
                banner = null,
            )
        }
    }

    fun onShowModelPicker(show: Boolean) {
        _ui.update { it.copy(showModelPicker = show) }
    }

    fun onShowReasoningPicker(show: Boolean) {
        _ui.update { it.copy(showReasoningPicker = show) }
    }

    fun onSelectReasoningEffort(effort: String?) {
        val model = _ui.value.selectedModel
        val normalized = effort?.takeIf { it in model.reasoningEfforts }
        settings.saveReasoningEffort(model.id, normalized)
        _ui.update {
            it.copy(
                reasoningEffort = normalized,
                showReasoningPicker = false,
            )
        }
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
        discardPendingAttachments()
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
        discardPendingAttachments()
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
        val removed = _ui.value.conversations.firstOrNull { it.id == conversationId }
        _ui.update { state ->
            val remaining = state.conversations.filterNot { it.id == conversationId }
            state.copy(
                conversations = remaining,
                activeId = if (state.activeId == conversationId) null else state.activeId,
                isStreaming = if (state.activeId == conversationId) false else state.isStreaming,
                pendingCommands = state.pendingCommands.filterNot { it.conversationId == conversationId },
            )
        }
        if (removed != null) {
            val attachments = removed.messages.flatMap { it.attachments }
            if (attachments.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) { attachmentStore.deleteAttachments(attachments) }
            }
        }
        persistAsync()
    }

    // ---- Sending and streaming -------------------------------------------

    fun onSend() {
        val state = _ui.value
        if (state.isStreaming || state.attachmentBusy) return
        val pendingAttachments = state.pendingAttachments
        val typedPrompt = state.composerText.trim()
        if (typedPrompt.isEmpty() && pendingAttachments.isEmpty()) return
        val prompt = typedPrompt.ifBlank { "Please review the attached file." }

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
            attachments = pendingAttachments,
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
        val tools = toolSpecsFor(model)

        _ui.update {
            it.copy(
                conversations = updatedConversations,
                activeId = conversationId,
                composerText = "",
                pendingAttachments = emptyList(),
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
                tools = tools,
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
        tools: List<ToolSpec>,
        depth: Int = 0,
    ) {
        val thisJob = currentCoroutineContext()[Job]
        val content = StringBuilder()
        val reasoning = StringBuilder()
        val searchQueries = LinkedHashSet<String>()
        val searchSources = LinkedHashMap<String, SearchSource>()
        val toolCalls = LinkedHashMap<String, ToolCall>()
        var failure: String? = null
        var cancelled = false
        var lastUiFlush = 0L

        try {
            // Keystore decryption, request serialization (including attachments)
            // and OkHttp client initialization happen on IO.
            val (request, chatProvider) = withContext(Dispatchers.IO) {
                val providerRequest = ProviderRequest(
                    model = model,
                    messages = messages,
                    apiKey = settings.secret(model.provider),
                    localBaseUrl = settings.localBaseUrl,
                    localModel = settings.localModel,
                    systemPrompt = systemPrompt,
                    webSearchEnabled = webSearchEnabled,
                    tools = tools,
                    reasoningEffort = settings.reasoningEffort(model.id),
                )
                providerRequest to ProviderRegistry.forProvider(model.provider)
            }
            val events = withContext(Dispatchers.IO) { chatProvider.stream(request) }

            events.collect { event ->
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
                    is ProviderEvent.ToolCallRequested -> {
                        toolCalls[event.call.id] = event.call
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
        } catch (cancelledError: CancellationException) {
            cancelled = true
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
                val failedWithNoText = text.isEmpty() && toolCalls.isEmpty()
                display = if (failedWithNoText) {
                    "Couldn't complete this reply.\n$finalError"
                } else {
                    "$text\n\n[Stream stopped: $finalError]"
                }
                banner = if (failedWithNoText) null else finalError
            }
            val completedToolCalls = toolCalls.values.toList()
            val overBudget = depth > MAX_TOOL_ITERATIONS
            val willContinueWithTools = !cancelled && finalError == null &&
                completedToolCalls.isNotEmpty() && !overBudget
            finishAssistantMessage(
                conversationId = conversationId,
                assistantId = assistantId,
                content = display,
                reasoning = thought,
                isError = finalError != null,
                banner = banner,
                job = thisJob,
                allowDesktopCommands = _ui.value.desktopToolsEnabled && _ui.value.desktopName != null &&
                    completedToolCalls.isEmpty(),
                searchQueries = searchQueries.toList(),
                searchSources = searchSources.values.toList(),
                toolCalls = if (overBudget) emptyList() else completedToolCalls,
                keepStreaming = willContinueWithTools,
            )
            if (streamJob === thisJob && !willContinueWithTools) streamingText.reset()
        }
        if (!cancelled && failure == null && toolCalls.isNotEmpty() && depth <= MAX_TOOL_ITERATIONS) {
            continueWithToolCalls(
                conversationId = conversationId,
                model = model,
                calls = toolCalls.values.toList(),
                depth = depth,
                exhausted = depth == MAX_TOOL_ITERATIONS,
            )
        }
    }

    private suspend fun continueWithToolCalls(
        conversationId: String,
        model: ModelSpec,
        calls: List<ToolCall>,
        depth: Int,
        exhausted: Boolean,
    ) {
        val (token, deepSeekKey) = withContext(Dispatchers.IO) {
            settings.githubToken() to settings.secret(ProviderId.DEEPSEEK)
        }
        val state = _ui.value
        val conversation = state.conversations.firstOrNull { it.id == conversationId } ?: return
        val sourceAssistantId = conversation.messages.lastOrNull { message ->
            message.role == Role.ASSISTANT && message.toolCalls.any { call -> calls.any { it.id == call.id } }
        }?.id ?: conversation.messages.lastOrNull()?.id.orEmpty()
        val now = System.currentTimeMillis()
        val resultMessages = ArrayList<ChatMessage>(calls.size)
        val pendingNew = ArrayList<PendingCommand>()
        val searchAssistantQueries = LinkedHashSet<String>()
        val searchAssistantSources = LinkedHashMap<String, SearchSource>()

        fun toolMessage(call: ToolCall, content: String, isError: Boolean, exitCode: Int? = null) = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = Role.TOOL,
            content = content,
            modelId = model.id,
            createdAt = now + resultMessages.size,
            isError = isError,
            toolName = call.name,
            toolCallId = call.id,
            exitCode = exitCode,
        )

        calls.forEach { call ->
            if (exhausted) {
                resultMessages.add(
                    toolMessage(
                        call,
                        "Tool call limit reached; this tool was not executed. Answer the user with the information you already have.",
                        isError = true,
                    ),
                )
                return@forEach
            }
            if (call.name == "desktop_exec") {
                val args = parseToolArguments(call.arguments)
                val rawCommand = args.optText("command").trim()
                val command = if (rawCommand.startsWith("$ ")) rawCommand.removePrefix("$ ").trim() else rawCommand
                val desktopReady = state.desktopToolsEnabled && state.desktopName != null
                when {
                    !desktopReady -> resultMessages.add(
                        toolMessage(
                            call,
                            "Desktop shell commands are not available (desktop is not paired or Shell commands is off).",
                            isError = true,
                        ),
                    )
                    command.isBlank() || command.length > MAX_COMMAND_CHARS -> resultMessages.add(
                        toolMessage(call, "Invalid desktop command.", isError = true),
                    )
                    else -> pendingNew.add(
                        PendingCommand(
                            id = UUID.randomUUID().toString(),
                            conversationId = conversationId,
                            messageId = sourceAssistantId,
                            command = command,
                            toolCallId = call.id,
                            toolName = call.name,
                        ),
                    )
                }
                return@forEach
            }
            val outcome = withContext(Dispatchers.IO) { builtInTools.execute(call, token, deepSeekKey) }
            if (outcome.searchQueries.isNotEmpty() || outcome.searchSources.isNotEmpty()) {
                outcome.searchQueries.forEach { query ->
                    query.trim().takeIf { it.isNotEmpty() }?.let { searchAssistantQueries += it }
                }
                outcome.searchSources.forEach { source ->
                    if (source.url.isNotBlank()) {
                        val existing = searchAssistantSources[source.url]
                        searchAssistantSources[source.url] = if (existing == null) source else existing.copy(
                            title = existing.title.ifBlank { source.title },
                            snippet = existing.snippet.ifBlank { source.snippet },
                        )
                    }
                }
            }
            resultMessages.add(toolMessage(call, outcome.content, outcome.isError))
        }

        fun withAssistantSearchMetadata(messages: List<ChatMessage>): List<ChatMessage> {
            if (searchAssistantQueries.isEmpty() && searchAssistantSources.isEmpty()) return messages
            return messages.map { message ->
                if (message.id != sourceAssistantId) return@map message
                val mergedQueries = LinkedHashSet(message.searchQueries).apply {
                    addAll(searchAssistantQueries)
                }
                val mergedSources = LinkedHashMap<String, SearchSource>()
                message.sources.forEach { mergedSources[it.url] = it }
                searchAssistantSources.forEach { (url, source) -> mergedSources.putIfAbsent(url, source) }
                message.copy(
                    searchQueries = mergedQueries.toList(),
                    sources = mergedSources.values.toList(),
                )
            }
        }

        if (pendingNew.isNotEmpty()) {
            val updatedConversation = conversation.copy(
                modelId = model.id,
                messages = withAssistantSearchMetadata(conversation.messages + resultMessages),
                updatedAt = now,
            )
            val updatedConversations = state.conversations.map {
                if (it.id == conversationId) updatedConversation else it
            }
            _ui.update {
                it.copy(
                    conversations = updatedConversations,
                    pendingCommands = (it.pendingCommands + pendingNew).takeLast(30),
                    isStreaming = false,
                    banner = null,
                )
            }
            persistAsync()
            return
        }

        val assistantId = UUID.randomUUID().toString()
        val placeholder = ChatMessage(
            id = assistantId,
            role = Role.ASSISTANT,
            content = "",
            modelId = model.id,
            createdAt = now + resultMessages.size + 1,
        )
        val updatedConversation = conversation.copy(
            modelId = model.id,
            messages = withAssistantSearchMetadata(conversation.messages + resultMessages) + placeholder,
            updatedAt = now,
        )
        val updatedConversations = state.conversations.map {
            if (it.id == conversationId) updatedConversation else it
        }
        val requestMessages = trimForRequest(updatedConversation.messages.dropLast(1))
        val systemPrompt = systemPromptFor(model)
        val webSearchActive = state.webSearchEnabled && webSearchSupported(model)
        val tools = if (exhausted) emptyList() else toolSpecsFor(model)
        _ui.update {
            it.copy(
                conversations = updatedConversations,
                isStreaming = true,
                banner = null,
            )
        }
        persistAsync()
        streamingText.reset()
        runGeneration(
            conversationId = conversationId,
            assistantId = assistantId,
            model = model,
            messages = requestMessages,
            systemPrompt = systemPrompt,
            webSearchEnabled = webSearchActive,
            tools = tools,
            depth = depth + 1,
        )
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
        toolCalls: List<ToolCall>,
        keepStreaming: Boolean = false,
    ) {
        val now = System.currentTimeMillis()
        val desktopReady = allowDesktopCommands && !isError &&
            _ui.value.desktopToolsEnabled && _ui.value.desktopName != null
        val newCommands = if (desktopReady && toolCalls.isEmpty()) extractDesktopCommands(content) else emptyList()
        var didUpdateConversation = false
        _ui.update { state ->
            val isCurrent = job != null && streamJob === job
            val updatedConversations = state.conversations.map { conversation ->
                if (conversation.id != conversationId) return@map conversation
                val updatedMessages = conversation.messages.mapNotNull { message ->
                    if (message.id != assistantId) return@mapNotNull message
                    if (!isError && content.isEmpty() && reasoning.isEmpty() && toolCalls.isEmpty()) {
                        return@mapNotNull null
                    }
                    message.copy(
                        content = content,
                        reasoning = reasoning,
                        isError = isError,
                        searchQueries = searchQueries,
                        sources = searchSources,
                        toolCalls = toolCalls,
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
                isStreaming = if (isCurrent && !keepStreaming) false else state.isStreaming,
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
                if (command.isNativeTool) {
                    finishNativeCommand(command, ToolOutcome(exec.output, isError = false), exec.exitCode)
                } else {
                    startToolContinuation(command, exec)
                }
            }
        }
    }

    fun cancelCommand(commandId: String) {
        val command = _ui.value.pendingCommands.firstOrNull { it.id == commandId } ?: return
        if (command.state != CommandState.PENDING && command.state != CommandState.FAILED) return
        updateCommand(commandId) { it.copy(state = CommandState.CANCELLED) }
        if (command.isNativeTool) {
            finishNativeCommand(
                command,
                ToolOutcome("User cancelled the desktop command before it ran.", isError = true),
                exitCode = null,
            )
        }
    }

    /**
     * Appends the tool result for an approved/cancelled native desktop_exec
     * call. Continues the model turn only once every native command in the
     * conversation has been resolved, keeping provider tool-call history valid.
     */
    private fun finishNativeCommand(command: PendingCommand, outcome: ToolOutcome, exitCode: Int?) {
        val state = _ui.value
        val conversation = state.conversations.firstOrNull { it.id == command.conversationId } ?: return
        val model = state.selectedModel
        val now = System.currentTimeMillis()
        val toolMessage = ChatMessage(
            id = UUID.randomUUID().toString(),
            role = Role.TOOL,
            content = outcome.content,
            modelId = model.id,
            createdAt = now,
            isError = outcome.isError,
            toolName = command.toolName ?: "desktop_exec",
            toolCallId = command.toolCallId,
            exitCode = exitCode,
        )
        val otherPending = state.pendingCommands.any {
            it.id != command.id && it.conversationId == command.conversationId && it.isNativeTool &&
                (it.state == CommandState.PENDING || it.state == CommandState.RUNNING || it.state == CommandState.FAILED)
        }
        if (otherPending) {
            val updatedConversation = conversation.copy(
                messages = conversation.messages + toolMessage,
                updatedAt = now,
            )
            _ui.update { ui ->
                ui.copy(
                    conversations = ui.conversations.map { if (it.id == conversation.id) updatedConversation else it },
                )
            }
            persistAsync()
            return
        }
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
        val webSearchActive = state.webSearchEnabled && webSearchSupported(model)
        val tools = toolSpecsFor(model)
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
                tools = tools,
            )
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
        val tools = toolSpecsFor(model)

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
                tools = tools,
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
        val desktopEnabled = state.desktopToolsEnabled && state.desktopName != null
        return SystemPrompt.build(
            now = ZonedDateTime.now(),
            webSearchEnabled = state.webSearchEnabled && webSearchSupported(model),
            desktopEnabled = desktopEnabled,
            desktopName = state.desktopName,
            desktopNativeTool = desktopEnabled && state.toolsEnabled,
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

    // ---- Attachments ------------------------------------------------------

    fun addAttachments(uris: List<Uri>) {
        if (uris.isEmpty() || _ui.value.attachmentBusy) return
        val room = MAX_PENDING_ATTACHMENTS - _ui.value.pendingAttachments.size
        if (room <= 0) {
            _ui.update { it.copy(banner = "Up to $MAX_PENDING_ATTACHMENTS files per message.") }
            return
        }
        val selected = uris.take(room)
        _ui.update { it.copy(attachmentBusy = true, banner = null, attachmentNotice = null) }
        viewModelScope.launch {
            val (imported, errors) = withContext(Dispatchers.IO) {
                val ok = ArrayList<Attachment>()
                val failures = ArrayList<String>()
                selected.forEach { uri ->
                    runCatching { attachmentStore.import(uri) }
                        .onSuccess { ok.add(it) }
                        .onFailure { failures.add((it as? AttachmentException)?.message ?: "Could not attach that file.") }
                }
                ok to failures
            }
            val overflow = _ui.value.pendingAttachments.size + imported.size - MAX_PENDING_ATTACHMENTS
            val accepted = if (overflow > 0) imported.dropLast(overflow) else imported
            val dropped = if (overflow > 0) imported.takeLast(overflow) else emptyList()
            if (dropped.isNotEmpty()) {
                withContext(Dispatchers.IO) { attachmentStore.deleteAttachments(dropped) }
            }
            val message = when {
                errors.isNotEmpty() -> errors.first()
                uris.size > selected.size -> "Up to $MAX_PENDING_ATTACHMENTS files per message."
                else -> null
            }
            _ui.update { state ->
                state.copy(
                    pendingAttachments = (state.pendingAttachments + accepted).take(MAX_PENDING_ATTACHMENTS),
                    attachmentBusy = false,
                    banner = message ?: state.banner,
                )
            }
        }
    }

    fun removePendingAttachment(attachmentId: String) {
        val removed = _ui.value.pendingAttachments.firstOrNull { it.id == attachmentId } ?: return
        _ui.update { state ->
            state.copy(pendingAttachments = state.pendingAttachments.filterNot { it.id == attachmentId })
        }
        viewModelScope.launch(Dispatchers.IO) { attachmentStore.deleteAttachment(removed) }
    }

    private fun discardPendingAttachments() {
        val pending = _ui.value.pendingAttachments
        if (pending.isEmpty()) return
        _ui.update { it.copy(pendingAttachments = emptyList(), attachmentBusy = false) }
        viewModelScope.launch(Dispatchers.IO) { attachmentStore.deleteAttachments(pending) }
    }

    // ---- GitHub read-first integration -----------------------------------

    fun openGitHub() {
        _ui.update {
            it.copy(
                screen = Screen.GITHUB,
                showHistory = false,
                showModelPicker = false,
                githubError = null,
                githubNotice = null,
            )
        }
        val state = _ui.value
        if (state.githubConnected && state.githubRepos.isEmpty() && !state.githubLoading) {
            loadGitHubRepos()
        }
    }

    fun closeGitHub() {
        _ui.update {
            it.copy(
                screen = Screen.SETTINGS,
                githubSelectedRepo = null,
                githubDetail = null,
                githubDetailLoading = false,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubLoading = false,
                githubError = null,
                githubNotice = null,
            )
        }
    }

    fun connectGitHub(token: String) {
        val clean = token.trim()
        if (clean.isBlank()) {
            _ui.update { it.copy(githubError = "Enter a GitHub token.") }
            return
        }
        if (_ui.value.githubBusy) return
        _ui.update { it.copy(githubBusy = true, githubError = null, githubNotice = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val user = githubClient.user(clean)
                    if (!settings.saveGitHubAccount(clean, user)) {
                        throw GitHubException("Could not encrypt the token on this device.")
                    }
                    user
                }
            }
            outcome.onSuccess { user ->
                _ui.update {
                    it.copy(
                        githubBusy = false,
                        githubConnected = true,
                        githubLogin = user.login,
                        githubName = user.name,
                        githubRepos = emptyList(),
                        githubError = null,
                        githubNotice = "Connected as ${user.login}.",
                    )
                }
                loadGitHubRepos()
            }.onFailure { error ->
                _ui.update {
                    it.copy(
                        githubBusy = false,
                        githubError = (error as? GitHubException)?.message
                            ?: "Could not connect to GitHub. Check the token and connection.",
                    )
                }
            }
        }
    }

    fun disconnectGitHub() {
        settings.clearGitHub()
        _ui.update {
            it.copy(
                githubConnected = false,
                githubLogin = null,
                githubName = null,
                githubRepos = emptyList(),
                githubSelectedRepo = null,
                githubDetail = null,
                githubDetailLoading = false,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubLoading = false,
                githubBusy = false,
                githubError = null,
                githubNotice = "GitHub disconnected.",
            )
        }
    }

    fun refreshGitHubRepos() {
        if (!_ui.value.githubConnected) return
        loadGitHubRepos()
    }

    private fun loadGitHubRepos() {
        if (_ui.value.githubLoading) return
        _ui.update { it.copy(githubLoading = true, githubError = null) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val token = settings.githubToken() ?: throw GitHubException("GitHub is not connected.")
                    githubClient.repos(token)
                }
            }
            outcome.onSuccess { repos ->
                _ui.update { it.copy(githubLoading = false, githubRepos = repos) }
            }.onFailure { error ->
                _ui.update {
                    it.copy(
                        githubLoading = false,
                        githubError = (error as? GitHubException)?.message ?: "Could not load repositories.",
                    )
                }
            }
        }
    }

    fun openGitHubRepo(repo: GitHubRepo) {
        _ui.update {
            it.copy(
                githubSelectedRepo = repo,
                githubReadme = null,
                githubIssues = emptyList(),
                githubPulls = emptyList(),
                githubDetail = null,
                githubDetailLoading = false,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubLoading = true,
                githubError = null,
                githubNotice = null,
            )
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val token = settings.githubToken() ?: throw GitHubException("GitHub is not connected.")
                    GitHubRepoBundle(
                        readme = githubClient.readme(token, repo.fullName),
                        issues = githubClient.issues(token, repo.fullName),
                        pulls = githubClient.pulls(token, repo.fullName),
                    )
                }
            }
            outcome.onSuccess { bundle ->
                if (_ui.value.githubSelectedRepo?.fullName != repo.fullName) return@onSuccess
                _ui.update {
                    it.copy(
                        githubLoading = false,
                        githubReadme = bundle.readme,
                        githubIssues = bundle.issues,
                        githubPulls = bundle.pulls,
                    )
                }
            }.onFailure { error ->
                _ui.update {
                    it.copy(
                        githubLoading = false,
                        githubError = (error as? GitHubException)?.message ?: "Could not load repository.",
                    )
                }
            }
        }
    }

    fun closeGitHubRepo() {
        _ui.update {
            it.copy(
                githubSelectedRepo = null,
                githubReadme = null,
                githubIssues = emptyList(),
                githubPulls = emptyList(),
                githubDetail = null,
                githubDetailLoading = false,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubLoading = false,
                githubError = null,
            )
        }
    }

    fun openGitHubIssue(issue: GitHubIssue) {
        val repo = _ui.value.githubSelectedRepo ?: return
        _ui.update {
            it.copy(
                githubDetail = issue,
                githubDetailLoading = true,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubError = null,
                githubNotice = null,
            )
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val token = settings.githubToken() ?: throw GitHubException("GitHub is not connected.")
                    GitHubDetailBundle(
                        issue = githubClient.issue(token, repo.fullName, issue.number),
                        comments = githubClient.comments(token, repo.fullName, issue.number),
                        diff = if (issue.isPullRequest) githubClient.pullDiff(token, repo.fullName, issue.number) else null,
                    )
                }
            }
            outcome.onSuccess { bundle ->
                if (_ui.value.githubDetail?.number != issue.number) return@onSuccess
                _ui.update {
                    it.copy(
                        githubDetailLoading = false,
                        githubDetail = bundle.issue,
                        githubComments = bundle.comments,
                        githubPullDiff = bundle.diff,
                    )
                }
            }.onFailure { error ->
                _ui.update {
                    it.copy(
                        githubDetailLoading = false,
                        githubError = (error as? GitHubException)?.message ?: "Could not load the item.",
                    )
                }
            }
        }
    }

    fun closeGitHubDetail() {
        _ui.update {
            it.copy(
                githubDetail = null,
                githubDetailLoading = false,
                githubComments = emptyList(),
                githubPullDiff = null,
                githubError = null,
            )
        }
    }

    fun attachGitHubRepoContext() {
        val repo = _ui.value.githubSelectedRepo ?: return
        val readme = _ui.value.githubReadme.orEmpty()
        val text = buildString {
            append("# GitHub repository: ").append(repo.fullName).append("\n")
            append("Default branch: ").append(repo.defaultBranch).append(" · ")
            append(if (repo.isPrivate) "private" else "public").append(" · ").append(repo.stars).append(" stars\n")
            if (repo.description.isNotBlank()) append("Description: ").append(repo.description).append("\n")
            if (repo.htmlUrl.isNotBlank()) append("URL: ").append(repo.htmlUrl).append("\n")
            if (readme.isNotBlank()) append("\n## README\n").append(readme.take(14_000))
        }
        attachContext("${repo.owner}-${repo.name}.md", text)
    }

    fun attachGitHubDetailContext() {
        val issue = _ui.value.githubDetail ?: return
        val repo = _ui.value.githubSelectedRepo ?: return
        val comments = _ui.value.githubComments
        val diff = _ui.value.githubPullDiff
        val kind = if (issue.isPullRequest) "PR" else "Issue"
        val text = buildString {
            append("# GitHub $kind: ").append(repo.fullName).append("#").append(issue.number).append("\n")
            append("Title: ").append(issue.title).append("\n")
            append("State: ").append(issue.state)
            append(" · Author: @").append(issue.author.ifBlank { "unknown" })
            if (issue.labels.isNotEmpty()) append(" · Labels: ").append(issue.labels.joinToString(", "))
            if (issue.isPullRequest && issue.headRef.isNotBlank()) {
                append(" · Branches: ").append(issue.headRef).append(" -> ").append(issue.baseRef)
            }
            append("\n")
            if (issue.htmlUrl.isNotBlank()) append("URL: ").append(issue.htmlUrl).append("\n")
            append("\n## Description\n").append(issue.body.take(10_000)).append("\n")
            if (comments.isNotEmpty()) {
                append("\n## Comments\n")
                comments.forEach { comment ->
                    append("\n### @").append(comment.author.ifBlank { "unknown" }).append("\n")
                    append(comment.body.take(3000)).append("\n")
                }
            }
            if (!diff.isNullOrBlank()) append("\n## Diff (truncated)\n```diff\n").append(diff.take(16_000)).append("\n```\n")
        }
        attachContext("${repo.name}-${if (issue.isPullRequest) "pr" else "issue"}-${issue.number}.md", text)
    }

    private fun attachContext(name: String, text: String) {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { attachmentStore.createContext(name, text) }
            }
            outcome.onSuccess { attachment ->
                _ui.update { state ->
                    val existing = state.pendingAttachments
                    if (existing.size >= MAX_PENDING_ATTACHMENTS) {
                        state.copy(githubError = "Up to $MAX_PENDING_ATTACHMENTS files per message.")
                    } else {
                        state.copy(
                            screen = Screen.CHAT,
                            pendingAttachments = existing + attachment,
                            githubSelectedRepo = null,
                            githubDetail = null,
                            githubDetailLoading = false,
                            githubComments = emptyList(),
                            githubPullDiff = null,
                            githubError = null,
                            githubNotice = null,
                        )
                    }
                }
            }.onFailure {
                _ui.update { it.copy(githubError = "Could not attach GitHub context.") }
            }
        }
    }

    fun setToolsEnabled(enabled: Boolean) {
        settings.toolsEnabled = enabled
        _ui.update { it.copy(toolsEnabled = enabled) }
    }

    fun setGitHubToolsEnabled(enabled: Boolean) {
        settings.githubToolsEnabled = enabled
        _ui.update { it.copy(githubToolsEnabled = enabled) }
    }

    private fun toolSpecsFor(model: ModelSpec): List<ToolSpec> {
        val state = _ui.value
        if (!state.toolsEnabled) return emptyList()
        val deepSeekClientSearch = state.webSearchEnabled && model.provider == ProviderId.DEEPSEEK &&
            model.id == "deepseek-flash"
        return builtInTools.specs(
            githubConnected = state.githubConnected,
            githubToolsEnabled = state.githubToolsEnabled,
            webFetchEnabled = true,
            desktopEnabled = state.desktopToolsEnabled && state.desktopName != null,
            clientWebSearchEnabled = deepSeekClientSearch,
        )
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
        val recent = sanitizeToolHistory(messages).takeLast(MAX_CONTEXT_MESSAGES)
        val kept = ArrayDeque<ChatMessage>()
        var chars = 0
        for (message in recent.asReversed()) {
            val length = message.content.length
            if (kept.isNotEmpty() && chars + length > MAX_CONTEXT_CHARS) break
            kept.addFirst(message)
            chars += length
        }
        // Bound attachment payloads: keep full files only on the newest few
        // turns and replace older ones with a text marker, so long chats do
        // not re-upload megabytes on every request.
        var attachmentMessages = 0
        var attachmentBytes = 0L
        val bounded = ArrayList<ChatMessage>(kept.size)
        for (message in kept.asReversed()) {
            if (message.attachments.isEmpty()) {
                bounded.add(message)
                continue
            }
            val bytes = message.attachments.sumOf { it.sizeBytes }
            val keep = message.role == Role.USER && attachmentMessages < MAX_CONTEXT_ATTACHMENT_MESSAGES &&
                attachmentBytes + bytes <= MAX_CONTEXT_ATTACHMENT_BYTES
            if (keep) {
                attachmentMessages++
                attachmentBytes += bytes
                bounded.add(message)
            } else {
                val omitted = message.attachments.joinToString(", ") { it.name }
                val note = "\n[Earlier attachments omitted from context: $omitted]"
                bounded.add(
                    message.copy(
                        content = message.content + note,
                        attachments = emptyList(),
                    ),
                )
            }
        }
        return bounded.asReversed()
    }

    private fun friendlyError(error: Throwable): String = when (error) {
        is java.net.UnknownHostException -> "Network unavailable. Check your connection and try again."
        is java.net.SocketTimeoutException -> "The provider took too long to respond."
        is javax.net.ssl.SSLException -> "Secure connection failed. Check your network and try again."
        else -> "Something went wrong. Try again."
    }

    private data class GitHubRepoBundle(
        val readme: String?,
        val issues: List<GitHubIssue>,
        val pulls: List<GitHubIssue>,
    )

    private data class GitHubDetailBundle(
        val issue: GitHubIssue,
        val comments: List<GitHubComment>,
        val diff: String?,
    )

    private companion object {
        const val UI_FLUSH_INTERVAL_MS = 50L
        const val MAX_CONTEXT_MESSAGES = 24
        const val MAX_CONTEXT_CHARS = 160_000
        const val MAX_CONTEXT_ATTACHMENT_MESSAGES = 2
        const val MAX_CONTEXT_ATTACHMENT_BYTES = 12L * 1024 * 1024
        const val MAX_COMMAND_CHARS = 2000
        const val MAX_TOOL_ITERATIONS = 4
        const val MAX_PENDING_ATTACHMENTS = 6
    }
}
