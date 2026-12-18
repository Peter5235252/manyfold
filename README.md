# Manyfold

**Many models. One private chat.**

Manyfold is an open-source, low-memory Android chat client for OpenAI, Anthropic Claude, Google Gemini, DeepSeek, and local OpenAI-compatible models. It is built for de-Googled and custom-ROM phones first: no Google Play Services, no accounts, no telemetry, no ads, and no bundled analytics.

> **Status:** `v0.1.0` initial vertical slice (December 18, 2026). The app builds, passes lint and 23 unit tests, and was exercised on a 2 GB Redmi 9AT running Yaoyoro Project 14.1 (Android 14). Real provider calls require your own API keys; no live keys were available during development, so request/response handling is covered by protocol tests rather than live billing tests.

<p>
  <img src="docs/screenshots/home-dark.png" width="23%" alt="Manyfold home screen in dark mode" />
  <img src="docs/screenshots/chat-dark.png" width="23%" alt="Manyfold demo chat in dark mode" />
  <img src="docs/screenshots/models-dark.png" width="23%" alt="Manyfold model picker" />
  <img src="docs/screenshots/settings-dark.png" width="23%" alt="Manyfold settings" />
</p>

More screenshots: [chat in light mode](docs/screenshots/chat-light.png), [chat history](docs/screenshots/history-dark.png).

## What works in v0.1

- **Streaming chat** with a model picker, setup hints, new chat, and saved chat history on the device.
- **Provider adapters:** OpenAI Responses, Anthropic Messages, Google Gemini, DeepSeek Chat Completions, and a generic OpenAI-compatible local server connector (Ollama, llama.cpp server, LM Studio, vLLM).
- **Model catalog snapshot for December 2026:** GPT-6.3 Astra, GPT-6.2 Sol, Claude Fable 5.2, Opus/Sonnet/Haiku 5.5, Gemini 4 Carbon/Neon/Hydrogen, DeepSeek V4.1 Flash 1214, and V4 Pro. Retired Gemini 4 Argon is not selectable; its ID aliases to Carbon.
- **Reasoning and code:** provider reasoning deltas are kept in a collapsible “Thinking” block; settled replies render fenced code blocks with a Copy button. During streaming, text is rendered as one lightweight plain `Text` and formatted once when the reply settles.
- **Offline demo stream:** a clearly labelled non-AI test model that works with no key and no network, so the UI can be evaluated immediately.
- **Secrets:** API keys and local server tokens are encrypted with AES-256-GCM using a key held in Android Keystore. There is no plaintext fallback.
- **Privacy defaults:** no accounts, no analytics, no ads; cloud backup and device-transfer rules exclude app data; cloud endpoints are fixed HTTPS URLs. Cleartext HTTP is permitted only for localhost/private LAN/link-local/Tailscale/single-label local hosts.
- **Low-memory UI:** fixed brand palette (no dynamic color), no image wallpaper/blur effects, no Navigation/DI/Room/Serialization libraries, R8 minification, and isolated streaming state. See [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Measured on the target 2 GB phone

Device: Redmi 9AT (`M2006C3LVG`, MediaTek MT6762G, 8× Cortex-A53, **1.84 GB RAM**, 720×1600 @ 60 Hz), Yaoyoro Project 14.1, Android 14, per-app heap growth limit **192 MB**. Release build, R8 enabled:

| Metric | Result |
|---|---|
| Release APK size | **1.47 MB** |
| Cold start (`am start -W`) | **1.37–1.64 s** (steady ~1.4 s) |
| Hot launch | **~0.1 s** |
| Total PSS (idle → after demo chat) | **45–52 MB** |
| Long-chat scrolling | **11 ms** median frame, 90th percentile 14 ms, **4.2%** janky frames (71 frames) |
| Mid-stream frames (demo stream) | **18 ms** median, 23.5% janky (17 frames) on this Helio G25-class CPU |
| Settings scrolling | **12 ms** median, **3.2%** janky (124 frames) |

The 2 GB device is an old, slow CPU; streaming text is intentionally throttled to ~15–20 UI updates per second while scrolling, typing, and navigation stay at display rate. Details and methodology are in [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Build

Requirements: JDK 17+ (JDK 21 tested), Android SDK Platform **37.1**, Build-Tools **36.0.0**, and Platform-Tools. The project uses AGP 9.5.3 (built-in Kotlin), Kotlin 2.5.0, Compose BOM 2026.12.00, and Gradle 9.9.4 via the wrapper.

```bash
# Point Gradle at your SDK (local.properties is git-ignored) or export ANDROID_HOME.
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
export JAVA_HOME=/path/to/jdk-21

./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release (minified + resource-shrunk, unsigned for F-Droid or your own signing key):

```bash
./gradlew :app:assembleRelease
# app/build/outputs/apk/release/app-release-unsigned.apk
```

No `google-services.json`, Play Services, Firebase, or proprietary SDK is required.

## Configure a model

Open **Settings** (gear icon):

1. **Cloud providers:** paste an OpenAI, Anthropic, Gemini, or DeepSeek API key and press **Save key**. Keys are encrypted on-device and only sent to that provider.
2. **Local server:** enter the base URL (for example `http://192.168.1.8:11434`), the model name (for example `qwen4-35b-a3b`), and an optional bearer token. Manyfold appends `/v1/chat/completions` when needed.
3. Pick a model from the chip at the top of the chat. If the selected model is not configured, a setup banner links straight to Settings.

**Subscription note:** a ChatGPT Plus or Claude Pro subscription is not an API key. v0.1 uses official API keys for all cloud providers. OpenAI’s **Sign in with ChatGPT** flow for open-source apps is a planned v0.1.5 addition; Anthropic does not permit Claude.ai subscription OAuth in third-party apps. See [docs/AUTH_AND_PROVIDERS.md](docs/AUTH_AND_PROVIDERS.md).

## Privacy and security

- Keys and server tokens are stored as Keystore-encrypted ciphertext in app-private preferences. Presence checks avoid decrypting keys at startup.
- Chat history is stored in the app-private sandbox. `allowBackup=false` plus `data_extraction_rules.xml` exclude it from cloud backup and device transfer.
- v0.1 chat history is **not yet separately encrypted** (SQLCipher/encrypted store is planned) and there is no encrypted export yet. Do not store secrets in prompts on rooted or shared devices.
- Tool/agent execution is not implemented yet; there is no autonomous action surface to abuse.
- Please report vulnerabilities privately — see [SECURITY.md](SECURITY.md).

## Project layout

```text
app/src/main/java/io/github/peter5235252/manyfold/
├── MainActivity.kt
├── data/
│   ├── Models.kt                 # bundled Dec 2026 catalog + provider metadata
│   ├── ChatModels.kt             # ChatMessage, Conversation, Role
│   ├── SecureKeyStore.kt         # Android Keystore AES-256-GCM
│   ├── SettingsStore.kt          # non-secret prefs + encrypted secrets
│   ├── ConversationStore.kt      # lightweight JSON persistence
│   └── provider/
│       ├── ChatProvider.kt       # request/events, SSE reader, HTTP errors
│       ├── LocalEndpoint.kt      # URL normalization + cleartext host policy
│       ├── OpenAiProvider.kt     # Responses API
│       ├── AnthropicProvider.kt  # Messages API
│       ├── GeminiProvider.kt     # streamGenerateContent?alt=sse
│       ├── OpenAiCompatibleProvider.kt
│       ├── DemoProvider.kt
│       └── ProviderRegistry.kt
└── ui/
    ├── ChatViewModel.kt          # state, single active generation, persistence
    ├── StreamingTextState.kt     # leaf-scoped snapshot state for streaming
    ├── ManyfoldApp.kt
    ├── ModelReadiness.kt
    ├── components/Common.kt      # BrandMark, provider colors
    ├── chat/                     # ChatScreen, Messages, bottom sheets
    ├── settings/SettingsScreen.kt
    └── theme/Theme.kt
```

## Documentation

- [Product requirements](docs/PRD.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Performance budget and measurements](docs/PERFORMANCE.md)
- [Model catalog snapshot (2026-12-18)](docs/MODEL_CATALOG.md)
- [Provider authentication notes](docs/AUTH_AND_PROVIDERS.md)
- [Security policy](SECURITY.md)
- [Contributing](CONTRIBUTING.md)

## Roadmap

- **v0.1.5:** OpenAI “Continue with ChatGPT” OAuth for open-source apps (feature-flagged), real-key integration smoke tests, release signing and F-Droid metadata.
- **v0.2:** on-device llama.cpp engine (Gemma 4 E2B/E4B, Qwen3.5 2B/4B), model manager with resumable downloads and SHA-256, encrypted database, LAN mDNS discovery, compare mode.
- **v0.3:** encrypted export/import, MCP client with explicit approvals, provider-native web search/BYO SearXNG, audio/video input, optional Gemini Live / realtime voice, foldable layout.
- **v1.0:** baseline profiles + Macrobenchmark CI, security review, signed reproducible releases.

## License

Manyfold is licensed under the **Apache License 2.0**. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

Manyfold is an independent project and is not affiliated with or endorsed by OpenAI, Anthropic, Google, DeepSeek, Alibaba, or any model provider. Model names and provider names are trademarks of their respective owners. “Manyfold” is a working project name.
