package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peter5235252.manyfold.data.Attachment
import io.github.peter5235252.manyfold.data.AttachmentKind
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.data.ToolCall
import io.github.peter5235252.manyfold.ui.CommandState
import io.github.peter5235252.manyfold.ui.PendingCommand
import io.github.peter5235252.manyfold.ui.StreamingTextState
import io.github.peter5235252.manyfold.ui.components.GitHubBadge
import io.github.peter5235252.manyfold.ui.components.ProviderBadge
import io.github.peter5235252.manyfold.ui.components.TerminalBadge
import io.github.peter5235252.manyfold.ui.components.WebBadge

@Composable
fun MessageList(
    messages: List<ChatMessage>,
    isStreaming: Boolean,
    streamingText: StreamingTextState,
    pendingCommands: List<PendingCommand>,
    onApproveCommand: (String) -> Unit,
    onCancelCommand: (String) -> Unit,
    listState: LazyListState,
    modifier: Modifier = Modifier,
) {
    val streamingId = if (isStreaming) messages.lastOrNull()?.id else null
    // Reverse layout anchors the newest message to the bottom above the
    // composer. While tokens arrive, LazyColumn keeps that item's bottom edge
    // stable without any scroll call on the UI thread.
    val newestFirst = remember(messages) { messages.asReversed() }
    LazyColumn(
        state = listState,
        modifier = modifier,
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(
            items = newestFirst,
            key = { it.id },
            contentType = { it.role },
        ) { message ->
            val commands = if (pendingCommands.isEmpty()) {
                emptyList()
            } else {
                pendingCommands.filter { it.messageId == message.id }
            }
            MessageItem(
                message = message,
                isStreaming = message.id == streamingId,
                streamingText = streamingText,
                commands = commands,
                onApproveCommand = onApproveCommand,
                onCancelCommand = onCancelCommand,
            )
        }
    }
}

@Composable
private fun MessageItem(
    message: ChatMessage,
    isStreaming: Boolean,
    streamingText: StreamingTextState?,
    commands: List<PendingCommand>,
    onApproveCommand: (String) -> Unit,
    onCancelCommand: (String) -> Unit,
) {
    when (message.role) {
        Role.USER -> UserMessage(message)
        Role.TOOL -> ToolResultCard(message)
        Role.ASSISTANT -> AssistantMessage(
            message = message,
            isStreaming = isStreaming,
            streamingText = streamingText,
            commands = commands,
            onApproveCommand = onApproveCommand,
            onCancelCommand = onCancelCommand,
        )
    }
}

@Composable
private fun UserMessage(message: ChatMessage) {
    val text = message.content
    val density = LocalDensity.current
    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val maxBubbleWidth = with(density) { (containerWidthPx * 0.84f).toDp() }
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomEnd = 6.dp, bottomStart = 20.dp)
    val gradient = remember(scheme.primary, scheme.tertiary) {
        Brush.linearGradient(listOf(scheme.primary, lerp(scheme.primary, scheme.tertiary, 0.32f)))
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
    ) {
        if (message.attachments.isNotEmpty()) {
            Column(
                modifier = Modifier.padding(bottom = 6.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                message.attachments.forEach { attachment ->
                    UserAttachmentChip(attachment)
                }
            }
        }
        if (text.isNotBlank()) {
            Box(
                modifier = Modifier
                    .widthIn(max = maxBubbleWidth)
                    .clip(shape)
                    .background(gradient),
            ) {
                Text(
                    text = text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
                    color = scheme.onPrimary,
                )
            }
        }
    }
}

@Composable
private fun UserAttachmentChip(attachment: Attachment) {
    val scheme = MaterialTheme.colorScheme
    val label = when (attachment.kind) {
        AttachmentKind.IMAGE -> "IMG"
        AttachmentKind.PDF -> "PDF"
        AttachmentKind.OFFICE -> "DOC"
        AttachmentKind.TEXT -> "TXT"
        AttachmentKind.GITHUB -> "GH"
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (attachment.kind == AttachmentKind.GITHUB) {
                GitHubBadge(size = 22.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(scheme.tertiary.copy(alpha = 0.16f), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.tertiary,
                        fontSize = 7.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = attachment.name,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
    }
}

@Composable
private fun AssistantMessage(
    message: ChatMessage,
    isStreaming: Boolean,
    streamingText: StreamingTextState?,
    commands: List<PendingCommand>,
    onApproveCommand: (String) -> Unit,
    onCancelCommand: (String) -> Unit,
) {
    val model = remember(message.modelId) {
        message.modelId.takeIf { it.isNotBlank() }?.let(ModelCatalog::byId)
    }
    val label = model?.displayName ?: "Assistant"

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 0.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model != null) {
                ProviderBadge(model.provider, size = 20.dp)
            } else {
                Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outline, CircleShape))
            }
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (isStreaming && streamingText != null) {
            StreamingBody(streamingText)
        } else {
            if (message.searchQueries.isNotEmpty() || message.sources.isNotEmpty()) {
                SearchSummaryCard(
                    queries = message.searchQueries,
                    sources = message.sources,
                    searching = false,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
            if (message.reasoning.isNotBlank()) {
                ReasoningBlock(message.reasoning)
            }
            if (message.toolCalls.isNotEmpty()) {
                ToolCallActivityCard(message.toolCalls)
            }
            if (message.content.isNotBlank()) {
                val blocks = remember(message.content) { parseContentBlocks(message.content) }
                val textColor = if (message.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                SelectionContainer {
                    MarkdownContent(blocks, textColor, hideDesktopExec = commands.isNotEmpty())
                }
            }
            for (command in commands) {
                CommandApprovalCard(command, onApproveCommand, onCancelCommand)
            }
        }
    }
}

@Composable
private fun StreamingBody(streamingText: StreamingTextState) {
    val reasoning = streamingText.reasoning
    val content = streamingText.content
    val searching = streamingText.searching
    val queries = streamingText.searchQueries
    val sources = streamingText.searchSources
    val hasSearch = searching || queries.isNotEmpty() || sources.isNotEmpty()

    if (hasSearch) {
        SearchSummaryCard(
            queries = queries,
            sources = sources,
            searching = searching,
            modifier = Modifier.padding(bottom = 10.dp),
        )
    }
    if (reasoning.isNotEmpty()) {
        ReasoningBlock(reasoning)
    }
    if (content.isNotEmpty()) {
        // One plain Text node during streaming: no Markdown parse, no selection
        // modifiers, no code-block subcomposition. Settled messages get full formatting.
        Text(
            text = content,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 23.sp),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
    } else if (!hasSearch && !searching) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.6.dp,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (reasoning.isNotEmpty()) "Thinking…" else "Connecting…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else if (reasoning.isNotEmpty() && !searching) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 1.6.dp,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Thinking…",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReasoningBlock(reasoning: String) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), CircleShape),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (expanded) "Thinking ▾" else "Thinking ▸",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (expanded) {
                Spacer(Modifier.size(6.dp))
                Text(
                    text = reasoning,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToolResultCard(message: ChatMessage) {
    if (message.toolName?.startsWith("desktop") == true || message.exitCode != null) {
        DesktopToolResultCard(message)
    } else {
        ProviderToolResultCard(message)
    }
}

@Composable
private fun ToolCallActivityCard(calls: List<ToolCall>) {
    val scheme = MaterialTheme.colorScheme
    val isGithub = calls.any { it.name.startsWith("github_") }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        color = scheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.75f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isGithub) GitHubBadge(size = 20.dp) else WebBadge(size = 20.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (isGithub) "GitHub tool call" else "Tool call",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            calls.forEach { call ->
                Spacer(Modifier.size(5.dp))
                Text(
                    text = call.name,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = scheme.primary,
                )
                val args = remember(call.arguments) {
                    call.arguments.replace(Regex("\\s+"), " ").take(220)
                }
                if (args.isNotBlank() && args != "{}") {
                    Text(
                        text = args,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopToolResultCard(message: ChatMessage) {
    val preview = remember(message.content) {
        val text = message.content.trimEnd()
        if (text.length <= MAX_TOOL_PREVIEW_CHARS) text else text.take(MAX_TOOL_PREVIEW_CHARS) + "\n…"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 0.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TerminalBadge(size = 22.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = if (message.exitCode == null) "Desktop · not run" else "Desktop · exit ${message.exitCode}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = preview,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun ProviderToolResultCard(message: ChatMessage) {
    val scheme = MaterialTheme.colorScheme
    val tool = message.toolName.orEmpty()
    val isGithub = tool.startsWith("github_")
    val isWeb = tool == "fetch_url"
    val preview = remember(message.content) {
        val text = message.content.trimEnd()
        if (text.length <= MAX_TOOL_PREVIEW_CHARS) text else text.take(MAX_TOOL_PREVIEW_CHARS) + "\n…"
    }
    val label = when {
        isGithub -> "GitHub · " + tool.removePrefix("github_").replace('_', ' ')
        isWeb -> "Web · fetch_url"
        else -> tool.ifBlank { "Tool" }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 0.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isGithub) GitHubBadge(size = 22.dp) else WebBadge(size = 22.dp)
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (message.isError) scheme.error else scheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = if (message.isError) scheme.errorContainer.copy(alpha = 0.55f) else scheme.surfaceContainerHighest,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = preview.ifBlank { "(empty result)" },
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    ),
                    color = if (message.isError) scheme.onErrorContainer else scheme.onSurface,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun CommandApprovalCard(
    command: PendingCommand,
    onApprove: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TerminalBadge(size = 24.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Desktop command",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (command.state == CommandState.PENDING) {
                    Text(
                        text = "Needs approval",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Spacer(Modifier.size(8.dp))
            Text(
                text = command.command,
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.size(8.dp))
            when (command.state) {
                CommandState.PENDING -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onCancel(command.id) }) { Text("Cancel") }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onApprove(command.id) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                    ) { Text("Run") }
                }
                CommandState.RUNNING -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.6.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Running…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CommandState.DONE -> Text(
                    text = "Ran on desktop · exit ${command.exitCode ?: "?"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (command.exitCode == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CommandState.FAILED -> Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = command.error ?: "Could not run the command.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.size(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { onCancel(command.id) }) { Text("Dismiss") }
                        Spacer(Modifier.width(4.dp))
                        Button(
                            onClick = { onApprove(command.id) },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                        ) { Text("Retry") }
                    }
                }
                CommandState.CANCELLED -> Text(
                    text = "Cancelled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val MAX_TOOL_PREVIEW_CHARS = 1200
