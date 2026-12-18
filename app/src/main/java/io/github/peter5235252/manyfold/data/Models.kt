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
    val shortName: String,
    val keyLabel: String,
    val keyHint: String,
    val description: String,
)

@Immutable
data class ModelSpec(
    val id: String,
    val provider: ProviderId,
    val displayName: String,
    val role: String,
    val context: String,
    val price: String,
    val tags: List<String>,
    val note: String = "",
    val setup: SetupKind = SetupKind.CLOUD_KEY,
)

/**
 * Bundled snapshot of the December 2026 model landscape.
 *
 * The app is designed to replace this with a signed remote catalog later; until
 * then this list is intentionally small, explicit and covered by unit tests.
 * See docs/MODEL_CATALOG.md for sources and the review date.
 */
object ModelCatalog {
    const val AS_OF = "2026-12-18"
    const val DEFAULT_MODEL_ID = "demo-stream"

    val providers: List<ProviderInfo> = listOf(
        ProviderInfo(
            id = ProviderId.OPENAI,
            name = "OpenAI",
            shortName = "OpenAI",
            keyLabel = "OpenAI API key",
            keyHint = "sk-…",
            description = "GPT-6.3 Astra and GPT-6.2 Sol through the Responses API. " +
                "ChatGPT-plan sign-in (Sign in with ChatGPT for open-source apps) is planned.",
        ),
        ProviderInfo(
            id = ProviderId.ANTHROPIC,
            name = "Anthropic",
            shortName = "Claude",
            keyLabel = "Anthropic API key",
            keyHint = "sk-ant-…",
            description = "Claude Fable 5.2, Opus 5.5, Sonnet 5.5 and Haiku 5.5 through the Messages API. " +
                "Claude Pro/Max subscription OAuth is not used.",
        ),
        ProviderInfo(
            id = ProviderId.GEMINI,
            name = "Google Gemini",
            shortName = "Gemini",
            keyLabel = "Gemini API key",
            keyHint = "AIza…",
            description = "Gemini 4 Carbon, Neon and Hydrogen through the Gemini API. " +
                "Hydrogen has a free tier; Carbon and Neon are paid-only.",
        ),
        ProviderInfo(
            id = ProviderId.DEEPSEEK,
            name = "DeepSeek",
            shortName = "DeepSeek",
            keyLabel = "DeepSeek API key",
            keyHint = "sk-…",
            description = "DeepSeek V4.1 Flash 1214 (open weights, MIT) and V4 Pro through the " +
                "OpenAI-compatible API. Off-peak pricing is 50% lower.",
        ),
        ProviderInfo(
            id = ProviderId.LOCAL,
            name = "Local server",
            shortName = "Local",
            keyLabel = "Server token (optional)",
            keyHint = "Optional bearer token",
            description = "Ollama, llama.cpp server, LM Studio, vLLM or any OpenAI-compatible " +
                "endpoint on your LAN. HTTP is only accepted for private/local addresses.",
        ),
        ProviderInfo(
            id = ProviderId.DEMO,
            name = "Demo",
            shortName = "Demo",
            keyLabel = "",
            keyHint = "",
            description = "An offline simulated stream for testing the interface. It is not an AI model " +
                "and never sends network requests.",
        ),
    )

    val models: List<ModelSpec> = listOf(
        // OpenAI — latest official models as of 2026-12-18.
        ModelSpec(
            id = "gpt-6.3-astra",
            provider = ProviderId.OPENAI,
            displayName = "GPT-6.3 Astra",
            role = "Flagship · coding, analysis, audio & video input",
            context = "1.05M",
            price = "$8 / $40",
            tags = listOf("Flagship", "Reasoning", "Vision", "Audio"),
            note = "Released Dec 11, 2026. Persistent mode is available in the Responses API (beta).",
        ),
        ModelSpec(
            id = "gpt-6.2-sol",
            provider = ProviderId.OPENAI,
            displayName = "GPT-6.2 Sol",
            role = "Everyday value · fast, capable, cheaper",
            context = "1.05M",
            price = "$2 / $10",
            tags = listOf("Value", "Vision"),
            note = "GPT-6.3 Sol has not been released; Sol 6.2 remains the value tier.",
        ),

        // Anthropic — 5.5 series plus Fable 5.2.
        ModelSpec(
            id = "claude-fable-5-2",
            provider = ProviderId.ANTHROPIC,
            displayName = "Claude Fable 5.2",
            role = "Top reasoning · long-horizon technical work",
            context = "1M",
            price = "$8 / $40",
            tags = listOf("Flagship", "Adaptive thinking"),
            note = "Released Nov 9, 2026. Fast mode is available at $16 / $80.",
        ),
        ModelSpec(
            id = "claude-opus-5-5",
            provider = ProviderId.ANTHROPIC,
            displayName = "Claude Opus 5.5",
            role = "Daily driver · coding and knowledge work",
            context = "1M",
            price = "$4 / $20",
            tags = listOf("Recommended", "Agentic"),
            note = "Released Sep 22, 2026. Anthropic recommends starting here for most work.",
        ),
        ModelSpec(
            id = "claude-sonnet-5-5",
            provider = ProviderId.ANTHROPIC,
            displayName = "Claude Sonnet 5.5",
            role = "Balanced speed, intelligence and cost",
            context = "1M",
            price = "$2 / $10",
            tags = listOf("Balanced"),
            note = "Released Sep 28, 2026.",
        ),
        ModelSpec(
            id = "claude-haiku-5-5",
            provider = ProviderId.ANTHROPIC,
            displayName = "Claude Haiku 5.5",
            role = "Fast and cheap · high-volume tasks",
            context = "1M",
            price = "$0.10 / $0.50",
            tags = listOf("Fast", "Cheap"),
            note = "Released Oct 7, 2026. Prompts over 100K tokens are billed at $0.50 / $2.50.",
        ),

        // Google — Gemini 4. Argon is intentionally absent: deprecated Dec 15, 2026.
        ModelSpec(
            id = "gemini-4-carbon",
            provider = ProviderId.GEMINI,
            displayName = "Gemini 4 Carbon",
            role = "Strongest reasoning · complex engineering & science",
            context = "1M",
            price = "$4 / $20",
            tags = listOf("Flagship", "Paid only", "Multimodal"),
            note = "Replaces the retired Gemini 4 Argon. Text, image, audio, video and documents.",
        ),
        ModelSpec(
            id = "gemini-4-neon",
            provider = ProviderId.GEMINI,
            displayName = "Gemini 4 Neon",
            role = "Frontier intelligence with faster end-to-end tasks",
            context = "1M",
            price = "$3 / $15",
            tags = listOf("Paid only", "Coding"),
            note = "Released Nov 18, 2026.",
        ),
        ModelSpec(
            id = "gemini-4-hydrogen",
            provider = ProviderId.GEMINI,
            displayName = "Gemini 4 Hydrogen",
            role = "Everyday speed · free tier available",
            context = "1M",
            price = "$1.50 / $7.50",
            tags = listOf("Free tier", "Fast"),
            note = "Free-tier prompts may be used to improve Google products; paid tier is not.",
        ),

        // DeepSeek — 1214 checkpoint behind the stable deepseek-flash alias.
        ModelSpec(
            id = "deepseek-flash",
            provider = ProviderId.DEEPSEEK,
            displayName = "DeepSeek V4.1 Flash",
            role = "Low-cost agent model · open weights · 1214 checkpoint",
            context = "1M",
            price = "$0.30 / $1.20 peak",
            tags = listOf("Open weights", "Off-peak −50%", "Vision"),
            note = "DeepSeek-V4.1-Flash-1214 (Dec 14, 2026), MIT weights. Cache hits cost $0.006 / $0.003.",
        ),
        ModelSpec(
            id = "deepseek-v4-pro",
            provider = ProviderId.DEEPSEEK,
            displayName = "DeepSeek V4 Pro",
            role = "Previous-generation hosted model",
            context = "1M",
            price = "$1.32 / $3.96 peak",
            tags = listOf("Legacy", "No vision"),
            note = "DeepSeek-V4-Pro-0813. No V4.1 Pro release has been announced.",
        ),

        // Local and offline testing.
        ModelSpec(
            id = "local-openai-compatible",
            provider = ProviderId.LOCAL,
            displayName = "Local server",
            role = "Ollama, llama.cpp, LM Studio, vLLM · your hardware",
            context = "Server-defined",
            price = "Free",
            tags = listOf("LAN", "Private", "OpenAI-compatible"),
            note = "The server URL and model name are set in Settings.",
            setup = SetupKind.LOCAL_SERVER,
        ),
        ModelSpec(
            id = "demo-stream",
            provider = ProviderId.DEMO,
            displayName = "Demo stream",
            role = "Offline UI test — not an AI model",
            context = "—",
            price = "Free",
            tags = listOf("Offline", "Test"),
            note = "Streams a fixed sample response with no network access.",
            setup = SetupKind.NONE,
        ),
    )

    /** Old or retired IDs that should never be sent to a provider again. */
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
