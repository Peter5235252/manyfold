# Manyfold

**Many models. One private chat.**

Manyfold is an open-source, low-memory Android chat client for OpenAI, Anthropic Claude, Google Gemini, DeepSeek, local OpenAI-compatible servers, and a paired desktop PC. It is built for de-Googled and custom-ROM phones: no Google Play Services, no accounts, no telemetry, no ads, and no bundled analytics.

Licensed under **GPL-3.0-only**.

> **Status:** `v0.2.0` (December 18, 2026). 67 Android unit tests and 4 desktop-agent tests pass; Android Lint reports no issues. The app has been exercised on a 2 GB Redmi 9AT running Yaoyoro Project 14.1 (Android 14), including real QR-link pairing, shell-command execution against the paired CachyOS desktop, live DeepSeek Markdown replies, and a live DeepSeek web-search answer with 13 sources from today's date. Real cloud-provider calls still need your own API keys; request/response handling is covered by protocol tests.

<p>
  <img src="docs/screenshots/home-dark.png" width="23%" alt="Manyfold home screen" />
  <img src="docs/screenshots/chat-dark.png" width="23%" alt="Manyfold demo chat" />
  <img src="docs/screenshots/models-dark.png" width="23%" alt="Manyfold model picker" />
  <img src="docs/screenshots/settings-dark.png" width="23%" alt="Manyfold settings" />
</p>

<p>
  <img src="docs/screenshots/desktop-approval.png" width="23%" alt="Desktop command awaiting approval" />
  <img src="docs/screenshots/desktop-result.png" width="23%" alt="Desktop command result and follow-up" />
  <img src="docs/screenshots/markdown-dark.png" width="23%" alt="Markdown headings, lists, table, quote and highlighted code" />
  <img src="docs/screenshots/search-dark.png" width="23%" alt="Web search card, sources, table and highlighted code" />
</p>

## What works in v0.2

- **Richer, still minimal UI** — graded brand mark, tinted provider badges, gradient user bubbles and send button, layered surface containers, soft empty-state glow, richer model picker/history/settings cards, search/tool cards and Markdown tables/callouts — all drawn statically with no blur, heavy images or new dependencies. No catalog dates, release blurbs or pricing essays in the app; model details live in docs.
- **Live web search (new)** — a **Web search** toggle (on by default, Settings) enables provider-native search with sources: OpenAI Responses `web_search`, Anthropic `web_search_20250305`, Gemini `google_search`, and DeepSeek `deepseek_web_search` (DeepSeek V4.1 Flash). Search queries, live "Searching the web…" state, and numbered clickable source rows render in a dedicated card; sources collapse to the top 4 with **Show all N sources**. Queries and sources are persisted with the reply. Demo stream simulates a search so the UI can be tested offline; local OpenAI-compatible servers do not provide search yet.
- **Current date & time in every prompt (new, hourly)** — every request starts with the local date, hour-precise time (`13:00`, `14:00`, …), time-of-day period, timezone and UTC offset, states that the device-clock value is authoritative so models do not hedge about it, and instructs not to label current/past dates as future. The timestamp is truncated to the start of the hour, so the system prompt stays byte-stable for provider prompt caching and rolls over on the hour; it is built fresh for each generation (including tool continuations) in `SystemPrompt.kt`.
- **More reliable tool calls (new)** — stricter `desktop-exec` prompt, parser accepts `desktop-exec`, `desktop_exec` and `desktop-exec-command`, strips a leading `$ `, and failed desktop commands now offer **Retry** / **Dismiss** instead of forcing a new chat.
- **Markdown replies** — headings (ATX and setext), paragraphs, bold/italic/bold-italic/strikethrough, inline code, clickable links and autolinks, bullets, nested ordered lists, task lists, blockquotes, GitHub-style callouts (`[!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`), horizontal rules, fenced code blocks with Copy and lightweight syntax highlighting, and GFM pipe tables with alignment and horizontal scrolling. Streaming stays on the fast plain-text path; the settled reply renders fully formatted Markdown in one pass.
- **Streaming chat** with a compact model picker, setup banner, new chat, and saved chat history on the device.
- **Provider adapters:** OpenAI Responses, Anthropic Messages, Google Gemini, DeepSeek Chat Completions, and a generic OpenAI-compatible local server connector (Ollama, llama.cpp server, LM Studio, vLLM).
- **Model catalog for December 2026:** GPT-6.3 Astra, GPT-6.2 Sol, GPT-6.1 Terra, GPT-6 Luna; Claude Fable 5.2, Opus/Sonnet/Haiku 5.5; Gemini 4 Carbon/Neon/Hydrogen; DeepSeek V4.1 Flash 1214 and V4 Pro. Retired Gemini 4 Argon is not selectable and aliases to Carbon.
- **Desktop bridge (new):** pair the phone with a PC agent via QR code, then let a model request shell commands that run only after you tap **Run**. Output returns to the model for a follow-up turn. Works across all providers via a simple `desktop-exec` block protocol; the offline Demo stream exercises the full loop without API keys.
- **Security basics:** API keys, server tokens and the desktop pairing are encrypted with AES-256-GCM using Android Keystore; backup/transfer excluded; cloud endpoints are fixed HTTPS; desktop pairing uses pinned HTTPS with a single-use QR token and hashed device tokens.
- **No GMS/Firebase/analytics/ads.** Only `INTERNET` and optional `CAMERA` permissions.
- **Low-memory design:** no Hilt/Navigation/Room/serialization/WorkManager/Coil/WebView; CameraX + ZXing load only when the QR scanner opens; R8 release build; streaming updates isolated to a small leaf composable.

## Desktop bridge in one minute

On the PC (tested on CachyOS x86-64 with Python 3.14, OpenSSL 4.1 and `qrencode`; Python stdlib only):

```bash
python3 desktop/manyfold_desktop.py serve
```

The agent prints a QR code and the same pairing link. It advertises the PC’s LAN address first and Tailscale address second. If the firewall blocks TCP 8765, allow it only on the LAN/Tailscale interface (see [docs/DESKTOP_BRIDGE.md](docs/DESKTOP_BRIDGE.md)).

On the phone:

1. **Settings → Desktop → Scan QR code** (or **Paste pairing link**).
2. After pairing, turn on **Shell commands**.
3. Ask a model something that needs the PC. When its reply contains a command block, a **Desktop command** card appears with **Cancel** and **Run**.
4. Tap **Run**. The command executes as your user in the PC’s home directory; the output returns as a tool result and the model continues.

**Nothing runs without the Run tap.** The pairing QR is single-use and expires; device tokens are stored hashed on the PC; only `exit/device/duration` lines are logged. Read [docs/DESKTOP_BRIDGE.md](docs/DESKTOP_BRIDGE.md) before exposing the port; this feature is remote command execution by design.

## Measured on the 2 GB target

Device: Redmi 9AT (`M2006C3LVG`, MediaTek MT6762G, 8× Cortex-A53, **1.84 GB RAM**, 720×1600 @ 60 Hz), Yaoyoro Project 14.1, Android 14, heap growth limit **192 MB**. R8 release build:

| Metric | Result |
|---|---:|
| Release APK | **~2.5 MB** (2.51 MB unsigned; 2.55 MB test-signed) |
| Cold start (`am start -W`) | **1.50–1.60 s** (steady; 1.58–1.60 s on final build) |
| Hot launch | **~0.1 s** |
| Total PSS | **~46–51 MB** idle → after chat (48.4 MB with rendered DeepSeek Markdown/search) |
| Chat streaming mid-stream frames | **18 ms** median, 23.5% janky on this Helio G25-class CPU |
| Long-chat scrolling* | **11 ms** median, 90th 14 ms, **4.2%** janky (71 frames) |
| Settings scrolling* | **12 ms** median, **3.2%** janky (124 frames) |

\* Scroll and streaming frame measurements were taken during the v0.1 performance pass; the list/streaming architecture is unchanged. Cold start, PSS and APK size were re-measured after the Markdown/search/visual work. Markdown is parsed once when a reply settles; streaming still renders plain text; visuals are static gradients, borders and vector badges. Method and caveats: [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Build

Requirements: JDK 17+ (JDK 21 tested), Android SDK Platform **37.1**, Build-Tools **36.0.0**, Platform-Tools. Toolchain: AGP 9.5.3 (built-in Kotlin), Kotlin 2.5.0, Compose BOM 2026.12.00, Gradle 9.9.4, CameraX 1.7.0, ZXing core 3.5.4.

```bash
echo "sdk.dir=/path/to/Android/Sdk" > local.properties   # git-ignored
export JAVA_HOME=/path/to/jdk-21

./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Minified release (unsigned; F-Droid or your own signing key):
./gradlew :app:assembleRelease
```

Desktop agent tests:

```bash
(cd desktop && python3 -m unittest -q test_manyfold_desktop.py)
```

No `google-services.json`, Play Services, Firebase, or proprietary SDK is required.

## Configure providers

Open **Settings** (gear icon). Cloud providers need an API key; **Local** accepts a base URL such as `http://192.168.1.50:11434`, a model name, and an optional token. A ChatGPT Plus or Claude Pro subscription is not an API key; OpenAI’s “Sign in with ChatGPT” flow for open-source apps is planned. See [docs/AUTH_AND_PROVIDERS.md](docs/AUTH_AND_PROVIDERS.md).

Demo stream works offline with no key and no network. With a desktop paired and Shell commands on, Demo stream emits a `desktop-exec` block so the approval chain can be tested safely.

## Security and privacy

- Keys, tokens and the desktop pairing record are stored as Keystore-encrypted ciphertext in app-private preferences; startup checks never decrypt them.
- Chat history is app-private JSON; `allowBackup=false` and `data_extraction_rules.xml` exclude everything from cloud backup and device transfer.
- v0.2 chat history is **not separately encrypted at rest** yet (planned with SQLCipher/Room). Do not paste secrets into prompts on rooted or shared devices.
- Desktop transport is HTTPS with the exact leaf certificate pinned from the pairing QR; device tokens are 256-bit and stored only as SHA-256 hashes on the PC. The agent never logs tokens or command output.
- Local OpenAI-compatible HTTP endpoints are accepted only for private/local addresses (`LocalEndpoint.validate`). Cloud provider URLs are hard-coded HTTPS.
- Report vulnerabilities privately — see [SECURITY.md](SECURITY.md).

## Project layout

```text
desktop/
├── manyfold_desktop.py        # zero-dependency HTTPS agent + QR pairing
└── test_manyfold_desktop.py

app/src/main/java/io/github/peter5235252/manyfold/
├── MainActivity.kt            # edge-to-edge Compose host + manyfold://pair deep link
├── data/
│   ├── Models.kt              # terse model catalog
│   ├── ChatModels.kt          # messages (user / assistant / tool)
│   ├── Desktop.kt             # pairing codec + pinned-HTTPS desktop client
│   ├── SecureKeyStore.kt      # Android Keystore AES-256-GCM
│   ├── SettingsStore.kt       # prefs + encrypted keys/tokens/pairing
│   ├── ConversationStore.kt   # lightweight JSON persistence
│   └── provider/              # OpenAI, Anthropic, Gemini, DeepSeek, local, demo
└── ui/
    ├── ChatViewModel.kt       # state, generation, desktop approval loop
    ├── StreamingTextState.kt  # leaf-scoped streaming state
    ├── ManyfoldApp.kt
    ├── chat/                  # ChatScreen, Messages, MarkdownParser, MarkdownRenderer, SearchCard, sheets
    ├── desktop/               # DesktopScreen, QrScannerScreen (CameraX + ZXing)
    ├── settings/              # SettingsScreen
    └── theme/Theme.kt
```

## Documentation

- [Desktop bridge guide](docs/DESKTOP_BRIDGE.md)
- [Product requirements](docs/PRD.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Performance budget and measurements](docs/PERFORMANCE.md)
- [Model catalog snapshot (2026-12-18)](docs/MODEL_CATALOG.md)
- [Provider authentication notes](docs/AUTH_AND_PROVIDERS.md)
- [Security policy](SECURITY.md)
- [Contributing](CONTRIBUTING.md)

## Roadmap

- **Next:** native provider tool-calling APIs (in addition to the uniform `desktop-exec` block), desktop file transfer/screenshot capture, OpenAI “Continue with ChatGPT” OAuth for open-source apps, encrypted chat database, baseline profiles + Macrobenchmark CI.
- **v0.3:** on-device llama.cpp engine (Gemma 4 E2B/E4B, Qwen3.5 2B/4B) in an optional arm64 flavor, LAN mDNS discovery, MCP client with approvals, provider-native search/BYO SearXNG, audio/video input, optional realtime voice.
- **v1.0:** security review, signed reproducible releases, F-Droid metadata.

## License

Manyfold is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License, version 3 only** (GPL-3.0-only). See [LICENSE](LICENSE) and [NOTICE](NOTICE).

Manyfold is an independent project and is not affiliated with or endorsed by OpenAI, Anthropic, Google, DeepSeek, Alibaba, or any model provider. Model and provider names are trademarks of their respective owners. Model weights listed in the catalog keep their own licenses (for example Apache-2.0 for Gemma/Qwen, MIT for DeepSeek). “Manyfold” is a working project name.
