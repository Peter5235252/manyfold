package io.github.peter5235252.manyfold.data.provider

import io.github.peter5235252.manyfold.data.ProviderId
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Lazily holds process-wide provider instances and a single OkHttp client.
 * Nothing here runs until the first network request, keeping cold start light.
 */
object ProviderRegistry {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // streams can be long-running
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val providers: Map<ProviderId, ChatProvider> by lazy {
        mapOf(
            ProviderId.OPENAI to OpenAiProvider(client),
            ProviderId.ANTHROPIC to AnthropicProvider(client),
            ProviderId.GEMINI to GeminiProvider(client),
            ProviderId.DEEPSEEK to OpenAiCompatibleProvider(client, deepSeek = true),
            ProviderId.LOCAL to OpenAiCompatibleProvider(client, deepSeek = false),
            ProviderId.DEMO to DemoProvider(),
        )
    }

    fun forProvider(id: ProviderId): ChatProvider = providers.getValue(id)
}
