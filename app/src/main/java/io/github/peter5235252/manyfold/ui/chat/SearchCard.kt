package io.github.peter5235252.manyfold.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.peter5235252.manyfold.data.SearchSource
import io.github.peter5235252.manyfold.ui.components.WebBadge

/**
 * Rich but lightweight card for provider-native web search: query summary,
 * live searching state, and clickable source rows with numbered badges.
 */
@Composable
internal fun SearchSummaryCard(
    queries: List<String>,
    sources: List<SearchSource>,
    searching: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!searching && queries.isEmpty() && sources.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val uniqueSources = remember(sources) { sources.distinctBy { it.url } }
    var expanded by remember { mutableStateOf(false) }
    val visibleSources = if (expanded) uniqueSources else uniqueSources.take(COLLAPSED_SOURCE_LIMIT)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.9f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WebBadge(size = 30.dp)
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (searching && uniqueSources.isEmpty()) "Searching the web…" else "Web search",
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                    )
                    if (queries.isNotEmpty()) {
                        Text(
                            text = queries.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                when {
                    searching -> CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 1.8.dp,
                        color = scheme.tertiary,
                    )
                    uniqueSources.isNotEmpty() -> Text(
                        text = "${uniqueSources.size} ${if (uniqueSources.size == 1) "source" else "sources"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary,
                        modifier = Modifier
                            .background(scheme.primaryContainer.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (uniqueSources.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.65f))
                Spacer(Modifier.height(4.dp))
                visibleSources.forEachIndexed { index, source ->
                    SourceRow(
                        index = index + 1,
                        source = source,
                        onClick = {
                            if (source.url.startsWith("http://") || source.url.startsWith("https://")) {
                                runCatching { uriHandler.openUri(source.url) }
                            }
                        },
                    )
                }
                if (uniqueSources.size > COLLAPSED_SOURCE_LIMIT) {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp),
                    ) {
                        Text(
                            text = if (expanded) "Show fewer" else "Show all ${uniqueSources.size} sources",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(
    index: Int,
    source: SearchSource,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val host = remember(source.url) { hostOf(source.url) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .size(22.dp)
                .background(scheme.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = index.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = source.title.ifBlank { host },
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = host,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = "Open source",
            tint = scheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(15.dp),
        )
    }
}

private fun hostOf(url: String): String =
    runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: url

private const val COLLAPSED_SOURCE_LIMIT = 4
