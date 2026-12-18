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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peter5235252.manyfold.data.ChatMessage
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.Role
import io.github.peter5235252.manyfold.ui.CommandState
import io.github.peter5235252.manyfold.ui.PendingCommand
import io.github.peter5235252.manyfold.ui.StreamingTextState
import io.github.peter5235252.manyfold.ui.components.providerColor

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
        Role.USER -> UserMessage(message.content)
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
private fun UserMessage(text: String) {
    val density = LocalDensity.current
    val containerWidthPx = LocalWindowInfo.current.containerSize.width
    val maxBubbleWidth = with(density) { (containerWidthPx * 0.84f).toDp() }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = maxBubbleWidth),
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 5.dp, bottomStart = 18.dp),
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 22.sp),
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
    val dotColor = if (model != null) providerColor(model.provider) else MaterialTheme.colorScheme.outline

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(dotColor, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
            )
        }

        if (isStreaming && streamingText != null) {
            StreamingBody(streamingText)
        } else {
            if (message.reasoning.isNotBlank()) {
                ReasoningBlock(message.reasoning)
            }
            if (message.content.isNotBlank()) {
                val blocks = remember(message.content) { parseContentBlocks(message.content) }
                val textColor = if (message.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                SelectionContainer {
                    ContentBlocks(blocks, textColor, hideDesktopExec = commands.isNotEmpty())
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
    } else {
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
    }
}

@Composable
private fun ContentBlocks(
    blocks: List<ContentBlock>,
    textColor: Color,
    hideDesktopExec: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (block in blocks) {
            when (block) {
                is ContentBlock.Prose -> Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp, lineHeight = 23.sp),
                    color = textColor,
                )
                is ContentBlock.Code -> {
                    val isDesktopExec = block.language.trim().substringBefore(' ')
                        .equals("desktop-exec", ignoreCase = true)
                    if (!(hideDesktopExec && isDesktopExec)) {
                        CodeBlock(block.language, block.code)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReasoningBlock(reasoning: String) {
    var expanded by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 11.dp, vertical = 8.dp),
        ) {
            Text(
                text = if (expanded) "Thinking ▾" else "Thinking ▸",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
private fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = language.ifBlank { "code" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(code.trimEnd('\n'))) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Copy", style = MaterialTheme.typography.labelSmall)
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    text = code.trimEnd('\n'),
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
private fun ToolResultCard(message: ChatMessage) {
    val preview = remember(message.content) {
        val text = message.content.trimEnd()
        if (text.length <= MAX_TOOL_PREVIEW_CHARS) text else text.take(MAX_TOOL_PREVIEW_CHARS) + "\n…"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(providerColor(ProviderId.LOCAL), CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Desktop · exit ${message.exitCode ?: "?"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
            )
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceVariant,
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
private fun CommandApprovalCard(
    command: PendingCommand,
    onApprove: (String) -> Unit,
    onCancel: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(providerColor(ProviderId.LOCAL), CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Desktop command",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                if (command.state == CommandState.PENDING) {
                    Text(
                        text = "Needs approval",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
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
                CommandState.FAILED -> Text(
                    text = command.error ?: "Could not run the command.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                CommandState.CANCELLED -> Text(
                    text = "Cancelled.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

internal sealed interface ContentBlock {
    data class Prose(val text: String) : ContentBlock
    data class Code(val language: String, val code: String) : ContentBlock
}

/**
 * Tiny fenced-code splitter. v0.1 supports prose + fenced code blocks only:
 * no heavy Markdown parser, no regex backtracking, no WebView. An unclosed
 * fence is treated as a streaming code block so it does not flash as raw
 * backticks while tokens arrive.
 */
internal fun parseContentBlocks(text: String): List<ContentBlock> {
    val blocks = ArrayList<ContentBlock>(4)
    var index = 0
    while (index < text.length) {
        val fence = text.indexOf("```", index)
        if (fence < 0) {
            val tail = text.substring(index).trim()
            if (tail.isNotEmpty()) blocks += ContentBlock.Prose(tail)
            break
        }
        val before = text.substring(index, fence).trim()
        if (before.isNotEmpty()) blocks += ContentBlock.Prose(before)

        val lineEnd = text.indexOf('\n', fence + 3)
        if (lineEnd < 0) {
            blocks += ContentBlock.Prose(text.substring(fence))
            break
        }
        val language = text.substring(fence + 3, lineEnd).trim().take(24)
        val closing = text.indexOf("```", lineEnd + 1)
        if (closing < 0) {
            blocks += ContentBlock.Code(language, text.substring(lineEnd + 1))
            break
        }
        blocks += ContentBlock.Code(language, text.substring(lineEnd + 1, closing))
        index = closing + 3
    }
    return blocks
}

private const val MAX_TOOL_PREVIEW_CHARS = 1200
