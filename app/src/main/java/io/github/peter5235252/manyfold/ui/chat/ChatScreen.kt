package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ModelSpec
import io.github.peter5235252.manyfold.ui.ChatUiState
import io.github.peter5235252.manyfold.ui.StreamingTextState
import io.github.peter5235252.manyfold.ui.components.BrandMark
import io.github.peter5235252.manyfold.ui.components.providerColor
import io.github.peter5235252.manyfold.ui.isModelReady
import io.github.peter5235252.manyfold.ui.setupHint

private val SUGGESTIONS = listOf(
    "Explain a tricky concept simply",
    "Draft a difficult email",
    "Review this piece of code",
    "Plan a weekend project",
)

@Composable
fun ChatScreen(
    state: ChatUiState,
    streamingText: StreamingTextState,
    onComposerChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onShowModelPicker: (Boolean) -> Unit,
    onShowHistory: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onNewChat: () -> Unit,
    onDismissBanner: () -> Unit,
) {
    val conversation = state.activeConversation
    val messages = conversation?.messages.orEmpty()
    val listState = rememberLazyListState()

    val setupText = state.setupHint()
    val bannerText = setupText ?: state.banner
    val bannerHasSettingsAction = setupText != null || state.banner?.contains("in Settings") == true
    val bannerCanDismiss = setupText == null

    // The message list is rendered in reverse (index 0 = newest, anchored at
    // the bottom). While tokens stream, LazyColumn keeps that bottom item
    // anchored without any per-token scroll call. We only scroll when the
    // conversation changes or a message is added and the user is near the end.
    val nearBottom by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount == 0 || (info.visibleItemsInfo.firstOrNull()?.index ?: 0) <= 1
        }
    }
    LaunchedEffect(conversation?.id) {
        if (conversation != null) listState.scrollToItem(0)
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && nearBottom) listState.scrollToItem(0)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        ChatTopBar(
            model = state.selectedModel,
            modelReady = state.isModelReady(state.selectedModel),
            onShowModelPicker = onShowModelPicker,
            onNewChat = onNewChat,
            onShowHistory = onShowHistory,
            onOpenSettings = onOpenSettings,
        )

        if (bannerText != null) {
            Banner(
                text = bannerText,
                showSettingsAction = bannerHasSettingsAction,
                canDismiss = bannerCanDismiss,
                onOpenSettings = onOpenSettings,
                onDismiss = onDismissBanner,
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty()) {
                EmptyState(onSuggestion = onComposerChange)
            } else {
                MessageList(
                    messages = messages,
                    isStreaming = state.isStreaming,
                    streamingText = streamingText,
                    listState = listState,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Composer(
            value = state.composerText,
            onValueChange = onComposerChange,
            onSend = onSend,
            onStop = onStop,
            isStreaming = state.isStreaming,
        )
    }
}

@Composable
private fun ChatTopBar(
    model: ModelSpec,
    modelReady: Boolean,
    onShowModelPicker: (Boolean) -> Unit,
    onNewChat: () -> Unit,
    onShowHistory: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Only model + readiness are passed in, so streaming updates do not
    // recompose the top bar.
    val info = ModelCatalog.provider(model.provider)
    val subtitle = if (modelReady) "${info.shortName} · ${model.price}" else "Setup needed"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = { onShowModelPicker(true) },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(providerColor(model.provider), CircleShape))
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Change model",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        IconButton(onClick = onNewChat, modifier = Modifier.size(42.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "New chat", modifier = Modifier.size(22.dp))
        }
        IconButton(onClick = { onShowHistory(true) }, modifier = Modifier.size(42.dp)) {
            Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Chat history", modifier = Modifier.size(21.dp))
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(42.dp)) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings", modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun Banner(
    text: String,
    showSettingsAction: Boolean,
    canDismiss: Boolean,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
            )
            if (showSettingsAction) {
                TextButton(
                    onClick = onOpenSettings,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Set up", style = MaterialTheme.typography.labelMedium)
                }
            }
            if (canDismiss) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyState(onSuggestion: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandMark(modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(18.dp))
        Text(
            text = "Many models.\nOne private chat.",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Use GPT-6.3 Astra, Claude, Gemini, DeepSeek or a local server — with keys encrypted on this device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        for (suggestion in SUGGESTIONS) {
            Surface(
                onClick = { onSuggestion(suggestion) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = suggestion,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No account · No telemetry · Built for 2 GB phones",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Composer(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    isStreaming: Boolean,
) {
    val canSend = value.isNotBlank() && !isStreaming
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                enabled = true,
                textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 6,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                text = "Message Manyfold…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Spacer(Modifier.width(6.dp))
            val buttonColor = when {
                isStreaming -> MaterialTheme.colorScheme.surfaceVariant
                canSend -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val iconColor = when {
                isStreaming -> MaterialTheme.colorScheme.onSurface
                canSend -> MaterialTheme.colorScheme.onPrimary
                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            }
            Box(
                modifier = Modifier
                    .padding(bottom = 5.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(buttonColor)
                    .clickable(enabled = isStreaming || canSend) {
                        if (isStreaming) onStop() else onSend()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isStreaming) Icons.Filled.Close else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (isStreaming) "Stop generating" else "Send message",
                    tint = iconColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
