package io.github.peter5235252.manyfold.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

enum class ToolRisk { READ_ONLY, WRITE }

data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: JSONObject,
    val risk: ToolRisk = ToolRisk.READ_ONLY,
)

data class ToolOutcome(
    val content: String,
    val isError: Boolean = false,
    val searchQueries: List<String> = emptyList(),
    val searchSources: List<SearchSource> = emptyList(),
)

fun parseToolArguments(raw: String): JSONObject =
    runCatching {
        if (raw.isBlank()) JSONObject() else JSONObject(raw)
    }.getOrDefault(JSONObject())

/**
 * Guarantees provider validity before a request: every assistant `toolCalls`
 * entry must be followed by tool messages matching its id, and orphan tool
 * messages are dropped. This heals old conversations that may have a dangling
 * call (for example after a stopped stream or an older tool-loop limit bug).
 */
fun sanitizeToolHistory(messages: List<ChatMessage>): List<ChatMessage> {
    val out = ArrayList<ChatMessage>(messages.size)
    var i = 0
    while (i < messages.size) {
        val message = messages[i]
        if (message.role == Role.TOOL && !message.toolCallId.isNullOrBlank()) {
            i++
            continue
        }
        if (message.role == Role.ASSISTANT && message.toolCalls.isNotEmpty()) {
            var j = i + 1
            val toolResults = ArrayList<ChatMessage>()
            while (j < messages.size) {
                val next = messages[j]
                if (next.role != Role.TOOL || next.toolCallId.isNullOrBlank()) break
                toolResults.add(next)
                j++
            }
            val resultIds = toolResults.mapNotNull { it.toolCallId }.toSet()
            val keptCalls = message.toolCalls.filter { it.id in resultIds }
            val keptIds = keptCalls.map { it.id }.toSet()
            val keptResults = toolResults.filter { it.toolCallId in keptIds }
            if (keptCalls.isNotEmpty()) {
                out.add(message.copy(toolCalls = keptCalls))
                out.addAll(keptResults)
            } else if (message.content.isNotBlank() || message.reasoning.isNotBlank()) {
                out.add(message.copy(toolCalls = emptyList()))
            }
            i = j
            continue
        }
        out.add(message)
        i++
    }
    return out
}

internal fun ToolSpec.toOpenAiFunction(): JSONObject = JSONObject()
    .put("type", "function")
    .put("name", name)
    .put("description", description)
    .put("parameters", parameters)

internal fun ToolSpec.toChatCompletionsFunction(): JSONObject = JSONObject()
    .put("type", "function")
    .put(
        "function",
        JSONObject()
            .put("name", name)
            .put("description", description)
            .put("parameters", parameters),
    )

internal fun ToolSpec.toAnthropicTool(): JSONObject = JSONObject()
    .put("name", name)
    .put("description", description)
    .put("input_schema", parameters)

internal fun ToolSpec.toGeminiFunctionDeclaration(): JSONObject = JSONObject()
    .put("name", name)
    .put("description", description)
    .put("parameters", geminiCompatibleSchema(parameters))

/** Gemini's OpenAPI-style function schema rejects JSON Schema keywords such as additionalProperties. */
internal fun geminiCompatibleSchema(schema: JSONObject): JSONObject {
    val out = JSONObject()
    val keys = schema.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (key == "additionalProperties" || key.startsWith("$")) continue
        when (val value = schema.opt(key)) {
            is JSONObject -> out.put(key, geminiCompatibleSchema(value))
            is JSONArray -> out.put(key, JSONArray().apply {
                for (i in 0 until value.length()) {
                    when (val item = value.opt(i)) {
                        is JSONObject -> put(geminiCompatibleSchema(item))
                        is JSONArray -> put(geminiCompatibleArray(item))
                        else -> put(item)
                    }
                }
            })
            else -> if (value != null) out.put(key, value)
        }
    }
    return out
}

private fun geminiCompatibleArray(array: JSONArray): JSONArray = JSONArray().apply {
    for (i in 0 until array.length()) {
        when (val item = array.opt(i)) {
            is JSONObject -> put(geminiCompatibleSchema(item))
            is JSONArray -> put(geminiCompatibleArray(item))
            else -> put(item)
        }
    }
}

private fun schemaObject(required: List<String>, properties: Map<String, JSONObject>): JSONObject {
    val props = JSONObject()
    properties.forEach { (name, schema) -> props.put(name, schema) }
    return JSONObject()
        .put("type", "object")
        .put("properties", props)
        .put("required", JSONArray(required))
        .put("additionalProperties", false)
}

private fun stringSchema(description: String): JSONObject =
    JSONObject().put("type", "string").put("description", description)

private fun optionalStringSchema(description: String): JSONObject =
    JSONObject().put("type", "string").put("description", description)

private fun numberSchema(description: String): JSONObject =
    JSONObject().put("type", "integer").put("description", description)

/** Built-in read-only tools: GitHub reads, workflow logs and safe public URL fetch. */
class BuiltInTools(
    private val github: GitHubClient = GitHubClient(),
) {
    fun specs(
        githubConnected: Boolean,
        githubToolsEnabled: Boolean,
        webFetchEnabled: Boolean = true,
        desktopEnabled: Boolean = false,
        clientWebSearchEnabled: Boolean = false,
    ): List<ToolSpec> = buildList {
        if (clientWebSearchEnabled) {
            add(
                ToolSpec(
                    "web_search",
                    "Search the public web for current events, releases, prices, schedules and recent facts. Returns titles, URLs and summaries to cite. Use this before answering time-sensitive questions.",
                    schemaObject(listOf("query"), mapOf("query" to stringSchema("Web search query"))),
                ),
            )
        }
        if (githubConnected && githubToolsEnabled) {
            add(
                ToolSpec(
                    "github_search_repos",
                    "Search the connected user's GitHub repositories. Returns full names, descriptions and default branches. Use this first if you are unsure of a repo's owner/name.",
                    schemaObject(listOf("query"), mapOf("query" to stringSchema("Repository search query"))),
                ),
            )
            add(
                ToolSpec(
                    "github_list_tree",
                    "List file paths in a GitHub repository (default branch unless ref is given).",
                    schemaObject(
                        listOf("repo"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "ref" to optionalStringSchema("Optional branch, tag or commit"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_read_file",
                    "Read a text file from a GitHub repository. Provide owner/name and the repository-relative path.",
                    schemaObject(
                        listOf("repo", "path"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "path" to stringSchema("File path inside the repository"),
                            "ref" to optionalStringSchema("Optional branch, tag or commit"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_search_code",
                    "Search code on GitHub, optionally limited to one repository.",
                    schemaObject(
                        listOf("query"),
                        mapOf(
                            "query" to stringSchema("Code search terms"),
                            "repo" to optionalStringSchema("Optional repository as owner/name"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_list_issues",
                    "List issues in a GitHub repository, newest first.",
                    schemaObject(
                        listOf("repo"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "state" to optionalStringSchema("open, closed or all (default open)"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_get_issue",
                    "Get one GitHub issue with its body and recent comments.",
                    schemaObject(
                        listOf("repo", "number"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "number" to numberSchema("Issue number"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_list_pulls",
                    "List pull requests in a GitHub repository.",
                    schemaObject(
                        listOf("repo"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "state" to optionalStringSchema("open, closed or all (default open)"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_get_pull",
                    "Get a pull request with its description and recent comments.",
                    schemaObject(
                        listOf("repo", "number"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "number" to numberSchema("Pull request number"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_get_pull_diff",
                    "Get the unified diff of a pull request.",
                    schemaObject(
                        listOf("repo", "number"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "number" to numberSchema("Pull request number"),
                        ),
                    ),
                ),
            )
            add(
                ToolSpec(
                    "github_get_workflow_runs",
                    "List recent GitHub Actions workflow runs for a repository.",
                    schemaObject(listOf("repo"), mapOf("repo" to stringSchema("Repository as owner/name"))),
                ),
            )
            add(
                ToolSpec(
                    "github_get_workflow_logs",
                    "Read logs for a GitHub Actions workflow run. Use github_get_workflow_runs first to get run_id.",
                    schemaObject(
                        listOf("repo", "run_id"),
                        mapOf(
                            "repo" to stringSchema("Repository as owner/name"),
                            "run_id" to numberSchema("Workflow run id"),
                        ),
                    ),
                ),
            )
        }
        if (desktopEnabled) {
            add(
                ToolSpec(
                    "desktop_exec",
                    "Run one shell command on the user's paired desktop PC (the user must approve each command). Use this for anything on the user's own computer — system info, files, apps, wallpaper, settings, diagnostics. Never use fetch_url or web search to inspect or change the user's own PC.",
                    schemaObject(listOf("command"), mapOf("command" to stringSchema("Shell command to run on the paired desktop"))),
                    risk = ToolRisk.WRITE,
                ),
            )
        }
        if (webFetchEnabled) {
            add(
                ToolSpec(
                    "fetch_url",
                    "Fetch a public http/https web page and return its readable text. Use for documentation, release notes or articles on the public web. Do not use this to inspect the user's own computer, localhost, or private network services; use desktop_exec for the paired PC.",
                    schemaObject(listOf("url"), mapOf("url" to stringSchema("Public URL to read"))),
                ),
            )
        }
    }

    fun execute(call: ToolCall, githubToken: String?, deepSeekApiKey: String? = null): ToolOutcome {
        val args = parseToolArguments(call.arguments)
        return try {
            when (call.name) {
                "github_search_repos" -> githubNeed(token = githubToken) { token ->
                    val repos = github.searchRepos(token, args.req("query"))
                    if (repos.isEmpty()) "No repositories found."
                    else repos.joinToString("\n") { "${it.fullName} — ${it.description.take(120)} (${if (it.isPrivate) "private" else "public"}, default: ${it.defaultBranch})" }
                }
                "github_list_tree" -> githubNeed(token = githubToken) { token ->
                    val paths = github.tree(token, args.req("repo"), args.optTextArg("ref"))
                    if (paths.isEmpty()) "Repository tree is empty."
                    else paths.joinToString("\n")
                }
                "github_read_file" -> githubNeed(token = githubToken) { token ->
                    github.readFile(token, args.req("repo"), args.req("path"), args.optTextArg("ref")).ifBlank { "File is empty or not readable as text." }
                }
                "github_search_code" -> githubNeed(token = githubToken) { token ->
                    github.searchCode(token, args.req("query"), args.optTextArg("repo"))
                }
                "github_list_issues" -> githubNeed(token = githubToken) { token ->
                    val issues = github.issues(token, args.req("repo"), args.optTextArg("state") ?: "open")
                    if (issues.isEmpty()) "No issues found."
                    else issues.joinToString("\n") { "#${it.number} [${it.state}] ${it.title} (@${it.author.ifBlank { "unknown" }})" }
                }
                "github_get_issue" -> githubNeed(token = githubToken) { token ->
                    val repo = args.req("repo")
                    val number = args.reqInt("number")
                    val issue = github.issue(token, repo, number)
                    val comments = runCatching { github.comments(token, repo, number) }.getOrDefault(emptyList())
                    buildString {
                        append("#${issue.number} ${issue.title}\n")
                        append("State: ${issue.state} · Author: @${issue.author.ifBlank { "unknown" }}")
                        if (issue.labels.isNotEmpty()) append(" · Labels: ${issue.labels.joinToString(", ")}")
                        append("\n\n${issue.body.take(8000)}\n")
                        if (comments.isNotEmpty()) {
                            append("\nRecent comments:\n")
                            comments.takeLast(10).forEach { comment ->
                                append("\n@${comment.author.ifBlank { "unknown" }}: ${comment.body.take(1200)}\n")
                            }
                        }
                    }
                }
                "github_list_pulls" -> githubNeed(token = githubToken) { token ->
                    val pulls = github.pulls(token, args.req("repo"), args.optTextArg("state") ?: "open")
                    if (pulls.isEmpty()) "No pull requests found."
                    else pulls.joinToString("\n") { "#${it.number} ${if (it.draft) "[draft] " else ""}${it.title} (@${it.author.ifBlank { "unknown" }}) ${it.headRef}→${it.baseRef}" }
                }
                "github_get_pull" -> githubNeed(token = githubToken) { token ->
                    val repo = args.req("repo")
                    val number = args.reqInt("number")
                    val pull = github.issue(token, repo, number)
                    val comments = runCatching { github.comments(token, repo, number) }.getOrDefault(emptyList())
                    buildString {
                        append("#${pull.number} ${pull.title}\n")
                        append("State: ${pull.state}")
                        if (pull.isPullRequest) append(" · PR")
                        append(" · Author: @${pull.author.ifBlank { "unknown" }}\n\n")
                        append(pull.body.take(8000))
                        append('\n')
                        if (comments.isNotEmpty()) {
                            append("\nRecent comments:\n")
                            comments.takeLast(10).forEach { append("\n@${it.author.ifBlank { "unknown" }}: ${it.body.take(1200)}\n") }
                        }
                    }
                }
                "github_get_pull_diff" -> githubNeed(token = githubToken) { token ->
                    github.pullDiff(token, args.req("repo"), args.reqInt("number")).ifBlank { "No diff available." }
                }
                "github_get_workflow_runs" -> githubNeed(token = githubToken) { token ->
                    val runs = github.workflowRuns(token, args.req("repo"))
                    if (runs.isEmpty()) "No workflow runs found."
                    else runs.joinToString("\n") { "${it.id} · ${it.name} · ${it.status}/${it.conclusion.ifBlank { "pending" }} · ${it.branch} · ${it.event}" }
                }
                "github_get_workflow_logs" -> githubNeed(token = githubToken) { token ->
                    github.workflowLogs(token, args.req("repo"), args.reqLong("run_id"))
                }
                "web_search" -> {
                    val apiKey = deepSeekApiKey?.takeIf { it.isNotBlank() }
                        ?: return ToolOutcome("DeepSeek API key is missing. Add it in Settings.", isError = true)
                    val query = args.req("query")
                    val items = DeepSeekSearch.search(apiKey, query)
                    if (items.isEmpty()) {
                        ToolOutcome("No web results for \"$query\".")
                    } else {
                        val content = buildString {
                            append("Web results for \"").append(query).append("\":\n")
                            items.forEachIndexed { index, item ->
                                append("${index + 1}. ").append(item.title.ifBlank { item.url }).append('\n')
                                append("   URL: ").append(item.url).append('\n')
                                val summary = item.summary.ifBlank { item.snippet }.take(900)
                                if (summary.isNotBlank()) append("   ").append(summary).append('\n')
                            }
                        }.take(12_000)
                        ToolOutcome(
                            content = content,
                            searchQueries = listOf(query),
                            searchSources = items.map { SearchSource(it.url, it.title, it.snippet.take(240)) },
                        )
                    }
                }
                "desktop_exec" -> ToolOutcome("Desktop commands require approval in the app.", isError = true)
                "fetch_url" -> WebFetch.fetch(args.req("url"))
                else -> ToolOutcome("Unknown tool: ${call.name}", isError = true)
            }
        } catch (error: IllegalArgumentException) {
            ToolOutcome(error.message ?: "Invalid tool arguments.", isError = true)
        } catch (error: GitHubException) {
            ToolOutcome(error.message ?: "GitHub request failed.", isError = true)
        } catch (error: Exception) {
            ToolOutcome("Tool failed: ${error.message ?: error.javaClass.simpleName}", isError = true)
        }
    }

    private inline fun githubNeed(token: String?, block: (String) -> String): ToolOutcome {
        val value = token?.takeIf { it.isNotBlank() }
            ?: return ToolOutcome("GitHub is not connected. Connect it in Settings.", isError = true)
        return ToolOutcome(block(value).take(GitHubClient.MAX_TEXT))
    }

    private fun JSONObject.req(name: String): String =
        optText(name).trim().ifBlank { throw IllegalArgumentException("Missing required argument: $name") }

    private fun JSONObject.optTextArg(name: String): String? =
        optText(name).trim().takeIf { it.isNotBlank() }

    private fun JSONObject.reqInt(name: String): Int =
        optInt(name, 0).takeIf { it > 0 } ?: throw IllegalArgumentException("Missing or invalid integer: $name")

    private fun JSONObject.reqLong(name: String): Long =
        optLong(name, 0L).takeIf { it > 0L } ?: throw IllegalArgumentException("Missing or invalid number: $name")
}

data class DeepSeekSearchItem(
    val title: String,
    val url: String,
    val snippet: String = "",
    val summary: String = "",
)

/**
 * DeepSeek standalone Search API, used as a client tool when native function
 * tools are active (DeepSeek's server deep-thinking search hides client tools
 * from the model when mixed in the same request).
 */
object DeepSeekSearch {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun search(apiKey: String, query: String, count: Int = 6): List<DeepSeekSearchItem> {
        val body = JSONObject()
            .put("query", query.take(10_000))
            .put("count", count.coerceIn(1, 50))
            .put("need_content", false)
            .toString()
        val request = Request.Builder()
            .url("https://api.deepseek.com/v1/tools/search")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("User-Agent", "Manyfold")
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(raw).optJSONObject("error")?.optText("message") }.getOrNull()
                throw IllegalStateException(
                    detail?.takeIf { it.isNotBlank() } ?: "Web search failed (HTTP ${response.code}).",
                )
            }
            return parseResults(raw)
        }
    }

    internal fun parseResults(raw: String): List<DeepSeekSearchItem> {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val array = root.optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val url = obj.optText("url")
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                add(
                    DeepSeekSearchItem(
                        title = obj.optText("title").ifBlank { url },
                        url = url,
                        snippet = obj.optText("snippet"),
                        summary = obj.optText("summary"),
                    ),
                )
            }
        }
    }
}

/** Safe public URL fetcher: blocks private/loopback hosts and returns readable text. */
object WebFetch {
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun fetch(rawUrl: String): ToolOutcome {
        var url = rawUrl.trim()
        if (url.isBlank()) return ToolOutcome("URL is empty.", isError = true)
        var current: URI
        repeat(4) { hop ->
            current = try {
                URI(url)
            } catch (_: Exception) {
                return ToolOutcome("Invalid URL.", isError = true)
            }
            val validation = validatePublicUrl(current)
            if (validation != null) return ToolOutcome(validation, isError = true)
            val request = Request.Builder()
                .url(current.toString())
                .header("User-Agent", "Manyfold/0.2 (+https://github.com/Peter5235252/manyfold)")
                .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json;q=0.8,*/*;q=0.5")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isRedirect) {
                    val location = response.header("Location")
                        ?: return ToolOutcome("Redirect without a location.", isError = true)
                    url = current.resolve(location).toString()
                    if (hop == 3) return ToolOutcome("Too many redirects.", isError = true)
                    return@repeat
                }
                if (!response.isSuccessful) {
                    return ToolOutcome("Could not fetch URL (HTTP ${response.code}).", isError = true)
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.isNotBlank() && !isTextContentType(contentType)) {
                    return ToolOutcome("URL is not a readable text page ($contentType).", isError = true)
                }
                val source = response.body.source()
                val buffer = okio.Buffer()
                while (true) {
                    val read = source.read(buffer, 8192L)
                    if (read == -1L) break
                    if (buffer.size > MAX_BYTES) {
                        return ToolOutcome("Page is too large to read.")
                    }
                }
                val bytes = buffer.readByteArray()
                val charset = Regex("charset=([A-Za-z0-9_\\-]+)").find(contentType)?.groupValues?.get(1)
                    ?.let { runCatching { java.nio.charset.Charset.forName(it) }.getOrNull() }
                    ?: Charsets.UTF_8
                val raw = String(bytes, charset)
                val isHtml = contentType.contains("html") || raw.trimStart().startsWith("<")
                val text = if (isHtml) htmlToText(raw) else raw.trim()
                if (text.isBlank()) return ToolOutcome("Page contained no readable text.")
                return ToolOutcome("URL: $current\n\n${text.take(MAX_TEXT)}")
            }
        }
        return ToolOutcome("Too many redirects.", isError = true)
    }

    internal fun validatePublicUrl(uri: URI): String? {
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return "Only http and https URLs can be fetched."
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return "URL has no host."
        if (host.equals("localhost", ignoreCase = true) || host.endsWith(".local", ignoreCase = true) ||
            host.endsWith(".internal", ignoreCase = true)
        ) {
            return "Private or local addresses cannot be fetched."
        }
        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrElse {
            return "Could not resolve that host."
        }
        if (addresses.isEmpty()) return "Could not resolve that host."
        for (address in addresses) {
            if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
                address.isSiteLocalAddress || address.isMulticastAddress || isUniqueLocal(address) ||
                isCgnat(address)
            ) {
                return "Private or local addresses cannot be fetched."
            }
        }
        return null
    }

    private fun isUniqueLocal(address: InetAddress): Boolean {
        val bytes = address.address
        return address.address.size == 16 && (bytes[0].toInt() and 0xfe) == 0xfc
    }

    private fun isCgnat(address: InetAddress): Boolean {
        val bytes = address.address
        return bytes.size == 4 && (bytes[0].toInt() and 0xff) == 100 &&
            (bytes[1].toInt() and 0xc0) == 64
    }

    private fun isTextContentType(value: String): Boolean =
        value.startsWith("text/") || value.contains("json") || value.contains("xml") ||
            value.contains("javascript") || value.contains("xhtml")

    internal fun htmlToText(html: String): String {
        var text = html.replace(Regex("(?is)<script\\b.*?</script>"), " ")
            .replace(Regex("(?is)<style\\b.*?</style>"), " ")
            .replace(Regex("(?is)<noscript\\b.*?</noscript>"), " ")
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(text)?.groupValues?.get(1)?.trim()
        text = text.replace(Regex("(?is)<title[^>]*>.*?</title>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|tr|h[1-6]|section|article|pre|blockquote)>"), "\n")
            .replace(Regex("(?i)<li[^>]*>"), "- ")
            .replace(Regex("(?is)<[^>]+>"), " ")
        text = decodeEntities(text)
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { it.replace(Regex("[\\t \\u00a0]+"), " ").trim() }
        val out = StringBuilder()
        var blank = 0
        for (line in lines) {
            if (line.isEmpty()) {
                blank++
                if (blank <= 1 && out.isNotEmpty()) out.append('\n')
            } else {
                blank = 0
                out.append(line).append('\n')
            }
        }
        val body = out.toString().trim()
        return if (!title.isNullOrBlank() && !body.startsWith(title)) "# $title\n\n$body" else body
    }

    private fun decodeEntities(text: String): String {
        var result = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        result = Regex("&#x([0-9a-fA-F]+);").replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 0..0x10ffff) String(Character.toChars(code)) else match.value
        }
        result = Regex("&#(\\d+);").replace(result) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 0..0x10ffff) String(Character.toChars(code)) else match.value
        }
        return result
    }

    private const val MAX_BYTES = 512 * 1024L
    private const val MAX_TEXT = 14_000
}
