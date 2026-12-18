package io.github.peter5235252.manyfold.data

import androidx.compose.runtime.Immutable

enum class ProviderId(val key: String) {
    OPENAI("openai"),
    ANTHROPIC("anthropic"),
    GEMINI("gemini"),
    DEEPSEEK("deepseek"),
    LOCAL("local"),
    DEMO("demo");

    companion object {
        fun fromKey(key: String): ProviderId? = entries.firstOrNull { it.key == key }
    }
}

enum class SetupKind { NONE, CLOUD_KEY, LOCAL_SERVER }

@Immutable
data class ProviderInfo(
    val id: ProviderId,
    val name: String,
    val keyLabel: String,
    val keyHint: String,
)

@Immutable
data class ModelSpec(
    val id: String,
    val provider: ProviderId,
    val displayName: String,
    /** One short line shown in the picker; details live in docs/MODEL_CATALOG.md. */
    val meta: String,
    val setup: SetupKind = SetupKind.CLOUD_KEY,
)

/**
 * Bundled December 2026 catalog. The app UI stays deliberately terse; sources,
 * dates and release notes live in docs/MODEL_CATALOG.md.
 */
object ModelCatalog {
    const val AS_OF = "2026-12-18"
    const val DEFAULT_MODEL_ID = "demo-stream"

    val providers: List<ProviderInfo> = listOf(
        ProviderInfo(ProviderId.OPENAI, "OpenAI", "OpenAI API key", "sk-…"),
        ProviderInfo(ProviderId.ANTHROPIC, "Anthropic", "Anthropic API key", "sk-ant-…"),
        ProviderInfo(ProviderId.GEMINI, "Gemini", "Gemini API key", "AIza…"),
        ProviderInfo(ProviderId.DEEPSEEK, "DeepSeek", "DeepSeek API key", "sk-…"),
        ProviderInfo(ProviderId.LOCAL, "Local", "Local server", ""),
        ProviderInfo(ProviderId.DEMO, "Demo", "", ""),
    )

    val models: List<ModelSpec> = listOf(
        ModelSpec("gpt-6.3-astra", ProviderId.OPENAI, "GPT-6.3 Astra", "1.05M · $8/$40"),
        ModelSpec("gpt-6.2-sol", ProviderId.OPENAI, "GPT-6.2 Sol", "1.05M · $2/$10"),
        ModelSpec("gpt-6.1-terra", ProviderId.OPENAI, "GPT-6.1 Terra", "1.05M · $1/$5"),
        ModelSpec("gpt-6-luna", ProviderId.OPENAI, "GPT-6 Luna", "1.05M · $0.10/$0.50"),
        ModelSpec("claude-fable-5-2", ProviderId.ANTHROPIC, "Claude Fable 5.2", "1M · $8/$40"),
        ModelSpec("claude-opus-5-5", ProviderId.ANTHROPIC, "Claude Opus 5.5", "1M · $4/$20"),
        ModelSpec("claude-sonnet-5-5", ProviderId.ANTHROPIC, "Claude Sonnet 5.5", "1M · $2/$10"),
        ModelSpec("claude-haiku-5-5", ProviderId.ANTHROPIC, "Claude Haiku 5.5", "1M · $0.10/$0.50"),
        ModelSpec("gemini-4-carbon", ProviderId.GEMINI, "Gemini 4 Carbon", "1M · $4/$20"),
        ModelSpec("gemini-4-neon", ProviderId.GEMINI, "Gemini 4 Neon", "1M · $3/$15"),
        ModelSpec("gemini-4-hydrogen", ProviderId.GEMINI, "Gemini 4 Hydrogen", "1M · $1.50/$7.50"),
        ModelSpec("deepseek-flash", ProviderId.DEEPSEEK, "DeepSeek V4.1 Flash", "1M · $0.30/$1.20"),
        ModelSpec("deepseek-v4-pro", ProviderId.DEEPSEEK, "DeepSeek V4 Pro", "1M · $1.32/$3.96"),
        ModelSpec("local-openai-compatible", ProviderId.LOCAL, "Local server", "Your server", SetupKind.LOCAL_SERVER),
        ModelSpec("demo-stream", ProviderId.DEMO, "Demo stream", "Offline test", SetupKind.NONE),
    )

    /** Retired IDs that must never be sent to a provider again. */
    val deprecatedAliases: Map<String, String> = mapOf(
        "gemini-4-argon" to "gemini-4-carbon",
    )

    fun byId(id: String): ModelSpec {
        val resolved = deprecatedAliases[id] ?: id
        return models.firstOrNull { it.id == resolved } ?: models.first { it.id == DEFAULT_MODEL_ID }
    }

    fun provider(id: ProviderId): ProviderInfo = providers.first { it.id == id }

    fun modelsFor(provider: ProviderId): List<ModelSpec> = models.filter { it.provider == provider }
}
