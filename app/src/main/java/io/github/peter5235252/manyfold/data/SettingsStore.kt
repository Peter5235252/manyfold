package io.github.peter5235252.manyfold.data

import android.content.Context
import androidx.core.content.edit

/**
 * Non-secret preferences live here; API keys, server tokens and the desktop
 * pairing record go through [SecureKeyStore] and never touch this file.
 */
class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secrets = SecureKeyStore(context)

    var selectedModelId: String
        get() = prefs.getString(KEY_SELECTED_MODEL, null)
            ?.takeIf { id -> ModelCatalog.models.any { it.id == id } }
            ?: ModelCatalog.DEFAULT_MODEL_ID
        set(value) {
            prefs.edit { putString(KEY_SELECTED_MODEL, value) }
        }

    var localBaseUrl: String
        get() = prefs.getString(KEY_LOCAL_BASE_URL, "") ?: ""
        set(value) {
            prefs.edit { putString(KEY_LOCAL_BASE_URL, value.trim()) }
        }

    var localModel: String
        get() = prefs.getString(KEY_LOCAL_MODEL, null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_LOCAL_MODEL
        set(value) {
            prefs.edit { putString(KEY_LOCAL_MODEL, value.trim()) }
        }

    var webSearchEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEB_SEARCH, true)
        set(value) {
            prefs.edit { putBoolean(KEY_WEB_SEARCH, value) }
        }

    var toolsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TOOLS_ENABLED, true)
        set(value) {
            prefs.edit { putBoolean(KEY_TOOLS_ENABLED, value) }
        }

    fun reasoningEffort(modelId: String): String? {
        val model = ModelCatalog.models.firstOrNull { it.id == modelId } ?: return null
        return prefs.getString(KEY_REASONING_PREFIX + modelId, null)
            ?.takeIf { it in model.reasoningEfforts }
    }

    fun saveReasoningEffort(modelId: String, effort: String?) {
        val model = ModelCatalog.models.firstOrNull { it.id == modelId } ?: return
        val key = KEY_REASONING_PREFIX + modelId
        if (effort.isNullOrBlank() || effort !in model.reasoningEfforts) {
            prefs.edit { remove(key) }
        } else {
            prefs.edit { putString(key, effort) }
        }
    }

    fun secret(provider: ProviderId): String? {
        if (provider == ProviderId.DEMO) return null
        return secrets.get(secretName(provider))?.takeIf { it.isNotBlank() }
    }

    fun saveSecret(provider: ProviderId, value: String): Boolean {
        if (provider == ProviderId.DEMO) return true
        return secrets.put(secretName(provider), value.trim())
    }

    fun clearSecret(provider: ProviderId): Boolean {
        if (provider == ProviderId.DEMO) return true
        return secrets.remove(secretName(provider))
    }

    // ---- GitHub -----------------------------------------------------------

    val githubConnected: Boolean
        get() = secrets.contains(SECRET_GITHUB_TOKEN)

    val githubLogin: String?
        get() = prefs.getString(KEY_GITHUB_LOGIN, null)?.takeIf { it.isNotBlank() }

    val githubName: String?
        get() = prefs.getString(KEY_GITHUB_NAME, null)?.takeIf { it.isNotBlank() }

    var githubToolsEnabled: Boolean
        get() = prefs.getBoolean(KEY_GITHUB_TOOLS, true)
        set(value) {
            prefs.edit { putBoolean(KEY_GITHUB_TOOLS, value) }
        }

    fun githubToken(): String? = secrets.get(SECRET_GITHUB_TOKEN)?.takeIf { it.isNotBlank() }

    fun saveGitHubAccount(token: String, user: GitHubUser): Boolean {
        if (!secrets.put(SECRET_GITHUB_TOKEN, token.trim())) return false
        prefs.edit {
            putString(KEY_GITHUB_LOGIN, user.login)
            putString(KEY_GITHUB_NAME, user.name)
        }
        return true
    }

    fun clearGitHub(): Boolean {
        prefs.edit {
            remove(KEY_GITHUB_LOGIN)
            remove(KEY_GITHUB_NAME)
        }
        return secrets.remove(SECRET_GITHUB_TOKEN)
    }

    // ---- Paired desktop bridge -------------------------------------------

    /** Non-secret display info, available without decrypting at startup. */
    val desktopName: String?
        get() = prefs.getString(KEY_DESKTOP_NAME, null)?.takeIf { it.isNotBlank() }

    val desktopUrl: String?
        get() = prefs.getString(KEY_DESKTOP_URL, null)?.takeIf { it.isNotBlank() }

    var desktopToolsEnabled: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_TOOLS, false)
        set(value) {
            prefs.edit { putBoolean(KEY_DESKTOP_TOOLS, value) }
        }

    fun saveDesktopPairing(pairing: DesktopPairing): Boolean {
        val saved = secrets.put(SECRET_DESKTOP_PAIRING, DesktopPairingCodec.encodeStored(pairing))
        if (saved) {
            prefs.edit {
                putString(KEY_DESKTOP_NAME, pairing.name)
                putString(KEY_DESKTOP_URL, pairing.urls.firstOrNull().orEmpty())
            }
        }
        return saved
    }

    fun desktopPairing(): DesktopPairing? =
        secrets.get(SECRET_DESKTOP_PAIRING)?.let(DesktopPairingCodec::parseStored)

    fun clearDesktopPairing(): Boolean {
        prefs.edit {
            remove(KEY_DESKTOP_NAME)
            remove(KEY_DESKTOP_URL)
            putBoolean(KEY_DESKTOP_TOOLS, false)
        }
        return secrets.remove(SECRET_DESKTOP_PAIRING)
    }

    fun configuredProviders(): Set<ProviderId> = buildSet {
        add(ProviderId.DEMO)
        for (provider in listOf(ProviderId.OPENAI, ProviderId.ANTHROPIC, ProviderId.GEMINI, ProviderId.DEEPSEEK)) {
            // Presence check only: avoids Keystore decryption during app startup.
            if (secrets.contains(secretName(provider))) add(provider)
        }
        if (localBaseUrl.isNotBlank()) add(ProviderId.LOCAL)
    }

    private fun secretName(provider: ProviderId): String = when (provider) {
        ProviderId.LOCAL -> SECRET_LOCAL_TOKEN
        else -> "key_${provider.key}"
    }

    companion object {
        const val DEFAULT_LOCAL_MODEL = "qwen4-35b-a3b"

        private const val PREFS_NAME = "manyfold_settings"
        private const val KEY_SELECTED_MODEL = "selected_model_id"
        private const val KEY_LOCAL_BASE_URL = "local_base_url"
        private const val KEY_LOCAL_MODEL = "local_model"
        private const val SECRET_LOCAL_TOKEN = "token_local"
        private const val SECRET_DESKTOP_PAIRING = "desktop_pairing"
        private const val KEY_DESKTOP_NAME = "desktop_name"
        private const val KEY_DESKTOP_URL = "desktop_url"
        private const val KEY_DESKTOP_TOOLS = "desktop_tools_enabled"
        private const val KEY_WEB_SEARCH = "web_search_enabled"
        private const val KEY_TOOLS_ENABLED = "tools_enabled"
        private const val KEY_REASONING_PREFIX = "reasoning_effort_"
        private const val SECRET_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_LOGIN = "github_login"
        private const val KEY_GITHUB_NAME = "github_name"
        private const val KEY_GITHUB_TOOLS = "github_tools_enabled"
    }
}
