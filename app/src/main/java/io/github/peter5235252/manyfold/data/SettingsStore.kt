package io.github.peter5235252.manyfold.data

import android.content.Context
import androidx.core.content.edit

/**
 * Non-secret preferences live here; API keys and server tokens go through
 * [SecureKeyStore] and never touch this SharedPreferences file.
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
    }
}
