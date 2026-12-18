package io.github.peter5235252.manyfold.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.peter5235252.manyfold.data.ModelCatalog
import io.github.peter5235252.manyfold.data.ProviderId
import io.github.peter5235252.manyfold.data.ProviderInfo
import io.github.peter5235252.manyfold.data.SettingsStore
import io.github.peter5235252.manyfold.ui.ChatUiState
import io.github.peter5235252.manyfold.ui.components.GitHubBadge
import io.github.peter5235252.manyfold.ui.components.ProviderBadge
import io.github.peter5235252.manyfold.ui.components.TerminalBadge
import io.github.peter5235252.manyfold.ui.components.WebBadge

@Composable
fun SettingsScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenGitHub: () -> Unit,
    onToggleWebSearch: (Boolean) -> Unit,
    onToggleTools: (Boolean) -> Unit,
    onSaveKey: (ProviderId, String) -> Boolean,
    onClearKey: (ProviderId) -> Unit,
    onSaveLocal: (String, String, String?) -> Boolean,
    onClearLocal: () -> Unit,
) {
    // Secrets are intentionally held in plain remember (never rememberSaveable),
    // so unsaved key text cannot end up in the system's saved-instance-state bundle.
    var openAiInput by remember { mutableStateOf("") }
    var anthropicInput by remember { mutableStateOf("") }
    var geminiInput by remember { mutableStateOf("") }
    var deepSeekInput by remember { mutableStateOf("") }
    var localUrl by remember { mutableStateOf(state.localBaseUrl) }
    var localModel by remember { mutableStateOf(state.localModel) }
    var localToken by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(46.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "privacy") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "Keys are encrypted on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "desktop") {
                DesktopRow(desktopName = state.desktopName, onClick = onOpenDesktop)
            }

            item(key = "github") {
                GitHubRow(connected = state.githubConnected, login = state.githubLogin, onClick = onOpenGitHub)
            }

            item(key = "web_search") {
                WebSearchRow(enabled = state.webSearchEnabled, onToggle = onToggleWebSearch)
            }

            item(key = "tools") {
                ToolsRow(enabled = state.toolsEnabled, onToggle = onToggleTools)
            }

            state.settingsError?.let { message ->
                item(key = "error") { SettingsMessage(message, isError = true) }
            }
            state.settingsNotice?.let { message ->
                item(key = "notice") { SettingsMessage(message, isError = false) }
            }

            item(key = "openai") {
                ProviderKeyCard(
                    provider = ProviderId.OPENAI,
                    configured = ProviderId.OPENAI in state.configuredProviders,
                    input = openAiInput,
                    onInputChange = { openAiInput = it },
                    onSave = {
                        if (onSaveKey(ProviderId.OPENAI, openAiInput)) {
                            openAiInput = ""
                            focusManager.clearFocus()
                        }
                    },
                    onClear = { onClearKey(ProviderId.OPENAI) },
                )
            }
            item(key = "anthropic") {
                ProviderKeyCard(
                    provider = ProviderId.ANTHROPIC,
                    configured = ProviderId.ANTHROPIC in state.configuredProviders,
                    input = anthropicInput,
                    onInputChange = { anthropicInput = it },
                    onSave = {
                        if (onSaveKey(ProviderId.ANTHROPIC, anthropicInput)) {
                            anthropicInput = ""
                            focusManager.clearFocus()
                        }
                    },
                    onClear = { onClearKey(ProviderId.ANTHROPIC) },
                )
            }
            item(key = "gemini") {
                ProviderKeyCard(
                    provider = ProviderId.GEMINI,
                    configured = ProviderId.GEMINI in state.configuredProviders,
                    input = geminiInput,
                    onInputChange = { geminiInput = it },
                    onSave = {
                        if (onSaveKey(ProviderId.GEMINI, geminiInput)) {
                            geminiInput = ""
                            focusManager.clearFocus()
                        }
                    },
                    onClear = { onClearKey(ProviderId.GEMINI) },
                )
            }
            item(key = "deepseek") {
                ProviderKeyCard(
                    provider = ProviderId.DEEPSEEK,
                    configured = ProviderId.DEEPSEEK in state.configuredProviders,
                    input = deepSeekInput,
                    onInputChange = { deepSeekInput = it },
                    onSave = {
                        if (onSaveKey(ProviderId.DEEPSEEK, deepSeekInput)) {
                            deepSeekInput = ""
                            focusManager.clearFocus()
                        }
                    },
                    onClear = { onClearKey(ProviderId.DEEPSEEK) },
                )
            }

            item(key = "local") {
                LocalServerCard(
                    configured = state.localBaseUrl.isNotBlank(),
                    url = localUrl,
                    model = localModel,
                    token = localToken,
                    onUrlChange = { localUrl = it },
                    onModelChange = { localModel = it },
                    onTokenChange = { localToken = it },
                    onSave = {
                        val cleanUrl = localUrl.trim()
                        val cleanModel = localModel.trim().ifBlank { SettingsStore.DEFAULT_LOCAL_MODEL }
                        if (onSaveLocal(cleanUrl, cleanModel, localToken.takeIf { it.isNotBlank() })) {
                            localUrl = cleanUrl
                            localModel = cleanModel
                            localToken = ""
                            focusManager.clearFocus()
                        }
                    },
                    onClear = {
                        onClearLocal()
                        localUrl = ""
                        localToken = ""
                    },
                )
            }
        }
    }
}

@Composable
private fun DesktopRow(desktopName: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TerminalBadge(size = 32.dp)
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Desktop", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (desktopName != null) "Paired · $desktopName" else "Not paired",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun GitHubRow(connected: Boolean, login: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GitHubBadge(size = 32.dp)
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("GitHub", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = if (connected) "Connected · @${login.orEmpty()}" else "Not connected",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ToolsRow(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TerminalBadge(
                size = 32.dp,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Model tools", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "GitHub reads and web fetch",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun WebSearchRow(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WebBadge(size = 32.dp)
            Spacer(Modifier.size(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Web search", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Cloud models · with sources",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun SettingsMessage(message: String, isError: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun ProviderKeyCard(
    provider: ProviderId,
    configured: Boolean,
    input: String,
    onInputChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    val info = ModelCatalog.provider(provider)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(13.dp)) {
            ProviderHeader(info, configured)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = input,
                onValueChange = onInputChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text(if (configured) "Replace key" else info.keyLabel) },
                placeholder = { Text(info.keyHint) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onSave() }),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (configured) {
                    TextButton(onClick = onClear) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onSave,
                    enabled = input.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 7.dp),
                ) {
                    Text(if (configured) "Replace" else "Save")
                }
            }
        }
    }
}

@Composable
private fun ProviderHeader(info: ProviderInfo, configured: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProviderBadge(info.id, size = 26.dp)
        Spacer(Modifier.size(9.dp))
        Text(
            text = info.name,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (configured) "Saved" else "Not set",
            style = MaterialTheme.typography.labelSmall,
            color = if (configured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .background(
                    color = if (configured) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun LocalServerCard(
    configured: Boolean,
    url: String,
    model: String,
    token: String,
    onUrlChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    val info = ModelCatalog.provider(ProviderId.LOCAL)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(13.dp)) {
            ProviderHeader(info, configured)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text("Server URL") },
                placeholder = { Text("http://192.168.1.50:11434") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = model,
                onValueChange = onModelChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text("Model") },
                placeholder = { Text(SettingsStore.DEFAULT_LOCAL_MODEL) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
            )
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = token,
                onValueChange = onTokenChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text(if (configured) "Replace token (optional)" else "Token (optional)") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave() }),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (configured) {
                    TextButton(onClick = onClear) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onSave,
                    enabled = url.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 7.dp),
                ) {
                    Text("Save")
                }
            }
            Text(
                text = "Ollama, llama.cpp, LM Studio or vLLM. HTTP only on local networks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
