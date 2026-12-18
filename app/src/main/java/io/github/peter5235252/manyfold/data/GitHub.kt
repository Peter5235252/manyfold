package io.github.peter5235252.manyfold.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class GitHubException(message: String, val statusCode: Int? = null) : Exception(message)

data class GitHubUser(
    val login: String,
    val name: String = "",
    val avatarUrl: String = "",
)

data class GitHubRepo(
    val owner: String,
    val name: String,
    val fullName: String,
    val description: String = "",
    val isPrivate: Boolean = false,
    val defaultBranch: String = "main",
    val stars: Int = 0,
    val updatedAt: String = "",
    val htmlUrl: String = "",
)

data class GitHubIssue(
    val number: Int,
    val title: String,
    val state: String = "open",
    val isPullRequest: Boolean = false,
    val author: String = "",
    val body: String = "",
    val labels: List<String> = emptyList(),
    val comments: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val htmlUrl: String = "",
    val draft: Boolean = false,
    val headRef: String = "",
    val baseRef: String = "",
)

data class GitHubComment(
    val author: String = "",
    val body: String = "",
    val createdAt: String = "",
)

data class GitHubContent(
    val name: String,
    val path: String,
    val type: String,
    val size: Int = 0,
)

data class GitHubWorkflowRun(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String,
    val branch: String,
    val event: String,
    val htmlUrl: String,
    val createdAt: String,
)

data class GitHubDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Int,
    val interval: Int,
)

data class GitHubDevicePoll(
    val accessToken: String? = null,
    val error: String? = null,
    val slowDown: Boolean = false,
)

/** Pure JSON mapping used by [GitHubClient] and unit-tested without network. */
object GitHubJson {
    fun parseUser(obj: JSONObject): GitHubUser = GitHubUser(
        login = obj.optText("login"),
        name = obj.optText("name"),
        avatarUrl = obj.optText("avatar_url"),
    )

    fun parseRepo(obj: JSONObject): GitHubRepo {
        val owner = obj.optJSONObject("owner")?.optText("login").orEmpty()
        val name = obj.optText("name")
        return GitHubRepo(
            owner = owner,
            name = name,
            fullName = obj.optText("full_name").ifBlank { if (owner.isNotBlank()) "$owner/$name" else name },
            description = obj.optText("description"),
            isPrivate = obj.optBoolean("private", false),
            defaultBranch = obj.optText("default_branch").ifBlank { "main" },
            stars = obj.optInt("stargazers_count", 0),
            updatedAt = obj.optText("updated_at"),
            htmlUrl = obj.optText("html_url"),
        )
    }

    fun parseIssue(obj: JSONObject): GitHubIssue = GitHubIssue(
        number = obj.optInt("number", 0),
        title = obj.optText("title"),
        state = obj.optText("state").ifBlank { "open" },
        isPullRequest = obj.has("pull_request"),
        author = obj.optJSONObject("user")?.optText("login").orEmpty(),
        body = obj.optText("body"),
        labels = obj.optJSONArray("labels")?.let { array ->
            buildList {
                for (i in 0 until array.length()) {
                    val label = array.optJSONObject(i)?.optText("name") ?: continue
                    if (label.isNotBlank()) add(label)
                }
            }
        }.orEmpty(),
        comments = obj.optInt("comments", 0),
        createdAt = obj.optText("created_at"),
        updatedAt = obj.optText("updated_at"),
        htmlUrl = obj.optText("html_url"),
        draft = obj.optBoolean("draft", false),
    )

    fun parsePull(obj: JSONObject): GitHubIssue = GitHubIssue(
        number = obj.optInt("number", 0),
        title = obj.optText("title"),
        state = obj.optText("state").ifBlank { "open" },
        isPullRequest = true,
        author = obj.optJSONObject("user")?.optText("login").orEmpty(),
        body = obj.optText("body"),
        labels = obj.optJSONArray("labels")?.let { array ->
            buildList {
                for (i in 0 until array.length()) {
                    val label = array.optJSONObject(i)?.optText("name") ?: continue
                    if (label.isNotBlank()) add(label)
                }
            }
        }.orEmpty(),
        comments = obj.optInt("comments", 0),
        createdAt = obj.optText("created_at"),
        updatedAt = obj.optText("updated_at"),
        htmlUrl = obj.optText("html_url"),
        draft = obj.optBoolean("draft", false),
        headRef = obj.optJSONObject("head")?.optText("ref").orEmpty(),
        baseRef = obj.optJSONObject("base")?.optText("ref").orEmpty(),
    )

    fun parseComment(obj: JSONObject): GitHubComment = GitHubComment(
        author = obj.optJSONObject("user")?.optText("login").orEmpty(),
        body = obj.optText("body"),
        createdAt = obj.optText("created_at"),
    )

    fun parseContent(obj: JSONObject): GitHubContent = GitHubContent(
        name = obj.optText("name"),
        path = obj.optText("path"),
        type = obj.optText("type").ifBlank { "file" },
        size = obj.optInt("size", 0),
    )

    fun parseWorkflowRun(obj: JSONObject): GitHubWorkflowRun = GitHubWorkflowRun(
        id = obj.optLong("id", 0L),
        name = obj.optText("name"),
        status = obj.optText("status"),
        conclusion = obj.optText("conclusion"),
        branch = obj.optText("head_branch"),
        event = obj.optText("event"),
        htmlUrl = obj.optText("html_url"),
        createdAt = obj.optText("created_at"),
    )

    fun parseDeviceCode(obj: JSONObject): GitHubDeviceCode = GitHubDeviceCode(
        deviceCode = obj.optText("device_code"),
        userCode = obj.optText("user_code"),
        verificationUri = obj.optText("verification_uri").ifBlank { "https://github.com/login/device" },
        expiresIn = obj.optInt("expires_in", 900),
        interval = obj.optInt("interval", 5).coerceAtLeast(1),
    )

    fun parseDevicePoll(obj: JSONObject): GitHubDevicePoll = GitHubDevicePoll(
        accessToken = obj.optText("access_token").takeIf { it.isNotBlank() },
        error = obj.optText("error").takeIf { it.isNotBlank() },
        slowDown = obj.optText("error") == "slow_down",
    )
}

/**
 * Minimal GitHub REST v3 client built on the existing OkHttp + org.json stack.
 * All calls are blocking; callers run them on Dispatchers.IO.
 */
class GitHubClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = "https://api.github.com",
) {
    fun user(token: String): GitHubUser = GitHubJson.parseUser(getJson(token, "/user"))

    fun repos(token: String): List<GitHubRepo> {
        val array = getArray(token, "/user/repos?sort=updated&per_page=50&affiliation=owner,collaborator,organization_member")
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(GitHubJson.parseRepo(it)) }
            }
        }
    }

    fun searchRepos(token: String, query: String): List<GitHubRepo> {
        val array = getJson(token, "/search/repositories?q=${enc(query)}&per_page=15").optJSONArray("items") ?: JSONArray()
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(GitHubJson.parseRepo(it)) }
            }
        }
    }

    fun repo(token: String, fullName: String): GitHubRepo = GitHubJson.parseRepo(getJson(token, "/repos/${path(fullName)}"))

    fun readme(token: String, fullName: String): String? {
        val obj = runCatching { getJson(token, "/repos/${path(fullName)}/readme") }.getOrNull() ?: return null
        return decodeContent(obj)?.take(40_000)
    }

    fun issues(token: String, fullName: String, state: String = "open"): List<GitHubIssue> {
        val array = getArray(token, "/repos/${path(fullName)}/issues?state=${enc(state)}&per_page=30&sort=updated")
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val issue = GitHubJson.parseIssue(obj)
                if (!issue.isPullRequest) add(issue)
            }
        }
    }

    fun pulls(token: String, fullName: String, state: String = "open"): List<GitHubIssue> {
        val array = getArray(token, "/repos/${path(fullName)}/pulls?state=${enc(state)}&per_page=30&sort=updated")
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(GitHubJson.parsePull(it)) }
            }
        }
    }

    fun issue(token: String, fullName: String, number: Int): GitHubIssue =
        GitHubJson.parseIssue(getJson(token, "/repos/${path(fullName)}/issues/$number"))

    fun comments(token: String, fullName: String, number: Int): List<GitHubComment> {
        val array = getArray(token, "/repos/${path(fullName)}/issues/$number/comments?per_page=50")
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(GitHubJson.parseComment(it)) }
            }
        }
    }

    fun pullDiff(token: String, fullName: String, number: Int): String =
        getText(token, "/repos/${path(fullName)}/pulls/$number", "application/vnd.github.v3.diff").take(MAX_TEXT)

    fun contents(token: String, fullName: String, path: String = "", ref: String? = null): List<GitHubContent> {
        val query = if (ref.isNullOrBlank()) "" else "?ref=${enc(ref)}"
        val encodedPath = path.split('/').filter { it.isNotBlank() }.joinToString("/") { enc(it) }
        val suffix = if (encodedPath.isEmpty()) "/contents$query" else "/contents/$encodedPath$query"
        val text = getText(token, "/repos/${path(fullName)}$suffix")
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed)
            return buildList {
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let { add(GitHubJson.parseContent(it)) }
                }
            }
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyList()
        return listOf(GitHubJson.parseContent(obj))
    }

    fun readFile(token: String, fullName: String, path: String, ref: String? = null): String {
        val query = if (ref.isNullOrBlank()) "" else "?ref=${enc(ref)}"
        val encodedPath = path.split('/').filter { it.isNotBlank() }.joinToString("/") { enc(it) }
        val obj = getJson(token, "/repos/${path(fullName)}/contents/$encodedPath$query")
        val direct = obj.optText("content")
        if (direct.isNotBlank()) return decodeBase64(direct).take(MAX_TEXT)
        val raw = obj.optText("download_url")
        if (raw.startsWith("https://")) return fetchText(raw, token).take(MAX_TEXT)
        return ""
    }

    fun tree(token: String, fullName: String, ref: String? = null): List<String> {
        val repo = if (ref.isNullOrBlank()) repo(token, fullName) else null
        val branch = ref?.takeIf { it.isNotBlank() } ?: repo!!.defaultBranch
        val obj = getJson(token, "/repos/${path(fullName)}/git/trees/${enc(branch)}?recursive=1")
        val tree = obj.optJSONArray("tree") ?: return emptyList()
        return buildList {
            for (i in 0 until tree.length()) {
                if (size >= 600) break
                val item = tree.optJSONObject(i) ?: continue
                if (item.optText("type") == "blob") add(item.optText("path"))
            }
        }
    }

    fun searchCode(token: String, query: String, repo: String? = null): String {
        val q = if (repo.isNullOrBlank()) query else "$query repo:$repo"
        val obj = getJson(token, "/search/code?q=${enc(q)}&per_page=15", "application/vnd.github.text-match+json")
        val items = obj.optJSONArray("items") ?: return "No code results."
        return buildString {
            append("Code results for \"$q\":\n")
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                append("- ${item.optJSONObject("repository")?.optText("full_name").orEmpty()}:${item.optText("path")}")
                val fragment = item.optJSONArray("text_matches")?.optJSONObject(0)?.optText("fragment").orEmpty()
                if (fragment.isNotBlank()) append("\n  ${fragment.replace('\n', ' ').take(180)}")
                append('\n')
            }
        }.take(MAX_TEXT)
    }

    fun workflowRuns(token: String, fullName: String): List<GitHubWorkflowRun> {
        val array = getJson(token, "/repos/${path(fullName)}/actions/runs?per_page=10")
            .optJSONArray("workflow_runs") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { add(GitHubJson.parseWorkflowRun(it)) }
            }
        }
    }

    fun workflowLogs(token: String, fullName: String, runId: Long): String {
        val request = Request.Builder()
            .url("$baseUrl/repos/${path(fullName)}/actions/runs/$runId/logs")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            val bytes = response.body.bytes()
            if (bytes.size > 20 * 1024 * 1024) throw GitHubException("Workflow log archive is too large.")
            val text = extractZipText(bytes)
            return (text.ifBlank { "No readable log output." }).take(MAX_LOG)
        }
    }

    fun deviceCode(clientId: String, scopes: String = "repo read:user"): GitHubDeviceCode {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", scopes)
            .build()
        return GitHubJson.parseDeviceCode(postForm(DEVICE_CODE_URL, body))
    }

    fun pollDeviceToken(clientId: String, deviceCode: String): GitHubDevicePoll {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("device_code", deviceCode)
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .build()
        return GitHubJson.parseDevicePoll(postForm(DEVICE_TOKEN_URL, body))
    }

    private fun postForm(url: String, body: FormBody): JSONObject {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(body)
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body.string()
            if (!response.isSuccessful) throw GitHubException("GitHub sign-in failed (${response.code}).", response.code)
            return runCatching { JSONObject(text) }.getOrElse { throw GitHubException("Unexpected GitHub response.") }
        }
    }

    private fun getJson(token: String, path: String, accept: String = "application/vnd.github+json"): JSONObject {
        val text = getText(token, path, accept)
        return runCatching { JSONObject(text) }.getOrElse { throw GitHubException("Unexpected response from GitHub.") }
    }

    private fun getArray(token: String, path: String): JSONArray {
        val text = getText(token, path)
        return runCatching { JSONArray(text) }.getOrElse { throw GitHubException("Unexpected response from GitHub.") }
    }

    private fun getText(token: String, path: String, accept: String = "application/vnd.github+json"): String {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Authorization", "Bearer $token")
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            return response.body.string()
        }
    }

    private fun fetchText(url: String, token: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", USER_AGENT)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw errorFor(response)
            return response.body.string()
        }
    }

    private fun errorFor(response: okhttp3.Response): GitHubException {
        val raw = runCatching { response.body.string() }.getOrDefault("")
        val detail = runCatching { JSONObject(raw).optText("message") }.getOrNull()
        val message = when (response.code) {
            401 -> "GitHub sign-in expired. Reconnect in Settings."
            403 -> if (detail?.contains("rate limit", ignoreCase = true) == true) {
                "GitHub rate limit reached. Try again later."
            } else {
                "GitHub refused this request (403). Check token permissions."
            }
            404 -> "GitHub item not found (404)."
            else -> detail?.takeIf { it.isNotBlank() } ?: "GitHub request failed (${response.code})."
        }
        return GitHubException(message, response.code)
    }

    private fun decodeContent(obj: JSONObject): String? {
        val content = obj.optText("content")
        if (content.isNotBlank()) return decodeBase64(content)
        val download = obj.optText("download_url")
        return null
    }

    private fun extractZipText(bytes: ByteArray): String {
        val isZip = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        if (!isZip) return bytes.toString(Charsets.UTF_8)
        val out = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory || entry.name.contains("..")) continue
                val buffer = ByteArrayOutputStream()
                val chunk = ByteArray(8 * 1024)
                var visited = 0
                while (true) {
                    val read = zip.read(chunk)
                    if (read <= 0) break
                    visited += read
                    if (visited > LOG_ENTRY_LIMIT) break
                    buffer.write(chunk, 0, read)
                }
                val text = buffer.toString(Charsets.UTF_8.name())
                if (text.isNotBlank()) {
                    out.append("--- ").append(entry.name).append(" ---\n").append(text).append('\n')
                }
                if (out.length >= MAX_LOG) break
            }
        }
        return out.toString()
    }

    private fun decodeBase64(raw: String): String = runCatching {
        String(Base64.getMimeDecoder().decode(raw), Charsets.UTF_8)
    }.getOrDefault("")

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun path(value: String): String = value.split('/').joinToString("/") { enc(it) }

    companion object {
        const val MAX_TEXT = 60_000
        const val MAX_LOG = 24_000
        private const val LOG_ENTRY_LIMIT = 512 * 1024
        private const val USER_AGENT = "Manyfold"
        private const val DEVICE_CODE_URL = "https://github.com/login/device/code"
        private const val DEVICE_TOKEN_URL = "https://github.com/login/oauth/access_token"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
