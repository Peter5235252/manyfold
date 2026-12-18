package io.github.peter5235252.manyfold.ui.github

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.peter5235252.manyfold.data.GitHubIssue
import io.github.peter5235252.manyfold.data.GitHubRepo
import io.github.peter5235252.manyfold.ui.ChatUiState
import io.github.peter5235252.manyfold.ui.chat.MarkdownContent
import io.github.peter5235252.manyfold.ui.chat.parseContentBlocks
import io.github.peter5235252.manyfold.ui.components.GitHubBadge

@Composable
fun GitHubScreen(
    state: ChatUiState,
    onBack: () -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onRefresh: () -> Unit,
    onOpenRepo: (GitHubRepo) -> Unit,
    onCloseRepo: () -> Unit,
    onOpenIssue: (GitHubIssue) -> Unit,
    onCloseDetail: () -> Unit,
    onAttachRepo: () -> Unit,
    onAttachDetail: () -> Unit,
    onToggleGitHubTools: (Boolean) -> Unit,
) {
    val navigateBack: () -> Unit = {
        when {
            state.githubDetail != null -> onCloseDetail()
            state.githubSelectedRepo != null -> onCloseRepo()
            else -> onBack()
        }
    }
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
            IconButton(onClick = navigateBack, modifier = Modifier.size(46.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = when {
                    state.githubDetail != null -> if (state.githubDetail.isPullRequest) "Pull request" else "Issue"
                    state.githubSelectedRepo != null -> state.githubSelectedRepo.name
                    else -> "GitHub"
                },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (state.githubConnected && state.githubSelectedRepo == null) {
                TextButton(onClick = onRefresh, enabled = !state.githubLoading) { Text("Refresh") }
            }
        }

        state.githubError?.let { GitHubBanner(it, isError = true) }
        state.githubNotice?.let { GitHubBanner(it, isError = false) }

        when {
            !state.githubConnected -> ConnectGitHub(onConnect = onConnect, busy = state.githubBusy)
            state.githubDetail != null -> GitHubDetailView(
                state = state,
                onAttach = onAttachDetail,
            )
            state.githubSelectedRepo != null -> GitHubRepoView(
                state = state,
                onOpenIssue = onOpenIssue,
                onAttachRepo = onAttachRepo,
            )
            else -> GitHubRepoList(
                state = state,
                onOpenRepo = onOpenRepo,
                onDisconnect = onDisconnect,
                onToggleGitHubTools = onToggleGitHubTools,
            )
        }
    }
}

@Composable
private fun GitHubBanner(message: String, isError: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun ConnectGitHub(onConnect: (String) -> Unit, busy: Boolean) {
    var token by remember { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GitHubBadge(size = 38.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Connect GitHub", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Read-first: repos, issues, pull requests and code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Paste a personal access token. It is encrypted with Android Keystore and stored only on this device. Read-only or fine-grained tokens with repository read access work; classic tokens can use the repo and read:user scopes.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            label = { Text("GitHub token") },
            placeholder = { Text("ghp_… or github_pat_…") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (token.isNotBlank() && !busy) onConnect(token) }),
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { onConnect(token) },
            enabled = token.isNotBlank() && !busy,
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 1.8.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("Checking token…")
            } else {
                Text("Connect")
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(
            onClick = {
                runCatching {
                    uriHandler.openUri("https://github.com/settings/tokens/new?scopes=repo,read:user&description=Manyfold")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Create a token on GitHub")
        }
    }
}

@Composable
private fun GitHubRepoList(
    state: ChatUiState,
    onOpenRepo: (GitHubRepo) -> Unit,
    onDisconnect: () -> Unit,
    onToggleGitHubTools: (Boolean) -> Unit,
) {
    var filter by remember { mutableStateOf("") }
    val visible = remember(state.githubRepos, filter) {
        val q = filter.trim().lowercase()
        if (q.isEmpty()) state.githubRepos
        else state.githubRepos.filter {
            it.fullName.lowercase().contains(q) || it.description.lowercase().contains(q)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GitHubBadge(size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.githubName?.takeIf { it.isNotBlank() } ?: "@${state.githubLogin.orEmpty()}",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@${state.githubLogin.orEmpty()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDisconnect) {
                        Text("Disconnect", color = MaterialTheme.colorScheme.error)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("GitHub tools", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Let models read repos, issues and PRs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = state.githubToolsEnabled, onCheckedChange = onToggleGitHubTools)
                }
            }
        }
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            label = { Text("Filter repositories") },
        )
        if (state.githubLoading && state.githubRepos.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp)
                Spacer(Modifier.width(10.dp))
                Text("Loading repositories…", style = MaterialTheme.typography.bodyMedium)
            }
        } else if (visible.isEmpty()) {
            Text(
                text = if (state.githubRepos.isEmpty()) "No repositories found." else "No matching repositories.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(visible, key = { it.fullName }, contentType = { "repo" }) { repo ->
                    RepoCard(repo, onClick = { onOpenRepo(repo) })
                }
            }
        }
    }
}

@Composable
private fun RepoCard(repo: GitHubRepo, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.8f)),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = repo.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (repo.isPrivate) {
                    Pill("Private", scheme.secondary, scheme.onSecondary)
                } else {
                    Pill("Public", scheme.primary, scheme.onPrimary)
                }
            }
            if (repo.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "★ ${repo.stars} · ${repo.defaultBranch}",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GitHubRepoView(
    state: ChatUiState,
    onOpenIssue: (GitHubIssue) -> Unit,
    onAttachRepo: () -> Unit,
) {
    val repo = state.githubSelectedRepo ?: return
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(13.dp)) {
                Text(repo.fullName, style = MaterialTheme.typography.titleMedium)
                if (repo.description.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        repo.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "★ ${repo.stars} · ${repo.defaultBranch} · ${if (repo.isPrivate) "Private" else "Public"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (repo.htmlUrl.isNotBlank()) {
                        TextButton(
                            onClick = { runCatching { uriHandler.openUri(repo.htmlUrl) } },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text("Open") }
                    }
                }
                Button(
                    onClick = onAttachRepo,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text("Attach repo to chat")
                }
            }
        }

        if (state.githubLoading) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp)
                Spacer(Modifier.width(9.dp))
                Text("Loading repository…", style = MaterialTheme.typography.bodySmall)
            }
        }
        state.githubReadme?.takeIf { it.isNotBlank() }?.let { readme ->
            SectionTitle("README")
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    val blocks = remember(readme) { parseContentBlocks(readme) }
                    MarkdownContent(
                        blocks = blocks,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        hideDesktopExec = true,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (!state.githubLoading) {
            SectionTitle("Issues · ${state.githubIssues.size}")
            if (state.githubIssues.isEmpty()) {
                EmptySection("No open issues.")
            } else {
                state.githubIssues.take(12).forEach { issue ->
                    IssueRow(issue, onClick = { onOpenIssue(issue) })
                }
            }
            Spacer(Modifier.height(8.dp))
            SectionTitle("Pull requests · ${state.githubPulls.size}")
            if (state.githubPulls.isEmpty()) {
                EmptySection("No open pull requests.")
            } else {
                state.githubPulls.take(12).forEach { pull ->
                    IssueRow(pull, onClick = { onOpenIssue(pull) })
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun GitHubDetailView(state: ChatUiState, onAttach: () -> Unit) {
    val issue = state.githubDetail ?: return
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(
                        text = issue.state.ifBlank { "open" },
                        container = if (issue.state == "open") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        content = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "#${issue.number} · @${issue.author.ifBlank { "unknown" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(issue.title, style = MaterialTheme.typography.titleMedium)
                if (issue.labels.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        issue.labels.forEach { label ->
                            Pill(label, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (issue.htmlUrl.isNotBlank()) {
                        TextButton(
                            onClick = { runCatching { uriHandler.openUri(issue.htmlUrl) } },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) { Text("Open on GitHub") }
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onAttach,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
                    ) { Text("Attach to chat") }
                }
            }
        }
        if (state.githubDetailLoading) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(22.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 1.8.dp)
                Spacer(Modifier.width(9.dp))
                Text("Loading details…", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            if (issue.body.isNotBlank()) {
                SectionTitle("Description")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        val blocks = remember(issue.body) { parseContentBlocks(issue.body) }
                        MarkdownContent(blocks, MaterialTheme.colorScheme.onSurface, hideDesktopExec = true)
                    }
                }
            }
            if (state.githubComments.isNotEmpty()) {
                SectionTitle("Comments · ${state.githubComments.size}")
                state.githubComments.takeLast(10).forEach { comment ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                    ) {
                        Column(modifier = Modifier.padding(11.dp)) {
                            Text(
                                text = "@${comment.author.ifBlank { "unknown" }}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = comment.body.take(1800),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
            state.githubPullDiff?.takeIf { it.isNotBlank() }?.let { diff ->
                SectionTitle("Diff · ${diff.length} chars")
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        Text(
                            text = diff.take(20_000),
                            style = androidx.compose.ui.text.TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 17.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = false,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 2.dp, top = 12.dp, bottom = 6.dp),
    )
}

@Composable
private fun EmptySection(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(12.dp),
        )
    }
}

@Composable
private fun IssueRow(issue: GitHubIssue, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 5.dp),
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier.padding(11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "#${issue.number}",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = scheme.primary,
            )
            Spacer(Modifier.width(9.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = issue.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "@${issue.author.ifBlank { "unknown" }}" +
                        if (issue.comments > 0) " · ${issue.comments} comments" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (issue.draft) {
                Spacer(Modifier.width(6.dp))
                Pill("Draft", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Pill(text: String, container: Color, content: Color) {
    Box(
        modifier = Modifier
            .background(container.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
        )
    }
}
