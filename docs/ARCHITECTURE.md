# Architecture

## Overview

Manyfold v0.1 is intentionally a **single Android module** with manual dependency wiring. Avoiding Hilt, Navigation Compose, Room, kotlinx.serialization, and WorkManager keeps the APK at ~1.5 MB and avoids class-loading work on 2 GB devices. Modules can be split when the on-device engine and MCP client arrive.

```text
MainActivity (edge-to-edge, Compose)
   └── ManyfoldApp
        ├── ChatScreen ── MessageList (reverse LazyColumn)
        │                  ├── StreamingBody (reads StreamingTextState only)
        │                  └── settled message (reasoning, Markdown-ish blocks, code Copy)
        ├── HistorySheet / ModelPickerSheet (Material3 ModalBottomSheet)
        └── SettingsScreen (provider key cards + local server card)
                 │
                 ▼
          ChatViewModel (AndroidViewModel, StateFlow<ChatUiState>)
             ├── SettingsStore ── SecureKeyStore (Android Keystore AES-256-GCM)
             ├── ConversationStore (app-private JSON, atomic replace)
             └── ProviderRegistry
                    ├── OpenAiProvider          (POST /v1/responses, store=false)
                    ├── AnthropicProvider       (POST /v1/messages)
                    ├── GeminiProvider          (POST /v1beta/models/{id}:streamGenerateContent?alt=sse)
                    ├── OpenAiCompatibleProvider (DeepSeek + local LAN servers)
                    └── DemoProvider            (offline deterministic stream)
```

## Data flow

1. **Send:** `ChatViewModel.onSend` validates the selected model’s setup, appends a user message and an empty assistant placeholder to the conversation, saves the user message, resets `StreamingTextState`, and starts one `streamJob`.
2. **Request:** on `Dispatchers.IO` the ViewModel reads the provider secret from Keystore, reads local server settings, builds a `ProviderRequest` (last 24 messages, max 160k characters), and gets a provider from `ProviderRegistry`.
3. **Stream:** each adapter returns `Flow<ProviderEvent>` (`TextDelta`, `ReasoningDelta`, `Done`). Requests run with OkHttp `execute()` on `Dispatchers.IO`; cancelling the flow cancels the OkHttp call so a blocked read unblocks immediately. SSE parsing is incremental via `SseAccumulator`.
4. **Render deltas:** on the main thread the collector appends to `StringBuilder`s and, at most every 50 ms, writes strings to `StreamingTextState.content` / `.reasoning`. Those are Compose snapshot states read only by the `StreamingBody` leaf. No conversation list, `ChatUiState`, top bar, or composer is invalidated by a token delta.
5. **Finish:** in `finally`, one `finishAssistantMessage` call writes final content/reasoning (or a friendly error) into `ChatUiState`, flips `isStreaming` when this job is still current, persists the conversation, and resets the streaming buffers. A cancelled generation keeps partial output; if nothing arrived, the empty placeholder is removed.
6. **Settle:** `AssistantMessage` switches from the plain streaming `Text` to the settled renderer: collapsible reasoning block, fenced-code parser, `SelectionContainer`, and copy buttons in one pass.

### Why reverse layout?

`MessageList` uses `LazyColumn(reverseLayout = true)` with `messages.asReversed()`. Index 0 is the newest message at the bottom. When the streaming item grows, LazyColumn keeps its bottom edge anchored without a per-token scroll call. `ChatScreen` scrolls to index 0 only when the conversation changes or a message is added while the user is near the bottom. This fixed both long-reply clipping and a source of jank.

## Canonical types

- `ChatMessage(id, role, content, reasoning, modelId, createdAt, isError)`
- `Conversation(id, title, modelId, messages, updatedAt)`
- `ProviderRequest(model, messages, apiKey, localBaseUrl, localModel)`
- `ProviderEvent.TextDelta | ReasoningDelta | Done`
- `ProviderException(message, statusCode?)`
- `ModelSpec(id, provider, displayName, role, context, price, tags, note, setup)`

Provider adapters normalize wire formats into these types. v0.1 handles text and reasoning deltas; tool calls, citations, images, usage and provider continuation tokens (Anthropic thinking signatures, Gemini thought signatures, OpenAI reasoning items, DeepSeek reasoning content) are not persisted yet. Preserving them is a requirement for the tool-calling milestone because stripping them breaks multi-turn tool use.

## Provider notes

| Adapter | Endpoint | Request shape | Parsed events |
|---|---|---|---|
| OpenAI | `https://api.openai.com/v1/responses` | `model`, `input` array of role/content, `store:false`, `stream:true` | `response.output_text.delta`, `response.reasoning_*_text.delta`, `response.completed`, `response.failed`/`error` |
| Anthropic | `https://api.anthropic.com/v1/messages` | `model`, `max_tokens:4096`, `stream:true`, `messages`, headers `x-api-key` + `anthropic-version: 2023-06-01` | `text_delta`, `thinking_delta`, initial text/thinking blocks, `message_stop`, `error` |
| Gemini | `…/v1beta/models/{model}:streamGenerateContent?alt=sse` | `contents` with `user`/`model` roles and `parts`, `generationConfig.maxOutputTokens=4096`, header `x-goog-api-key` | candidate parts (`thought:true` → reasoning), errors, prompt blocks |
| DeepSeek | `https://api.deepseek.com/chat/completions` | Chat Completions with `deepseek-flash` / `deepseek-v4-pro`, `stream_options.include_usage` | `delta.content`, `delta.reasoning_content` / `reasoning` |
| Local | `<base>/v1/chat/completions` (normalized) | Chat Completions, no `stream_options`, optional bearer token | same as DeepSeek; no usage chunk assumed |
| Demo | none | fixed sample text | simulated reasoning + text chunks, `Done` |

**Not yet exercised against live APIs.** The request builders and SSE parsers are covered by unit tests with fixture frames. Before a public release, each adapter must be smoke-tested with a real key, including HTTP error bodies (400/401/404/429/5xx).

## Catalog

`ModelCatalog` is a bundled snapshot (`AS_OF = 2026-12-18`). It contains provider metadata, models, setup kind (`NONE`, `CLOUD_KEY`, `LOCAL_SERVER`), and `deprecatedAliases` (`gemini-4-argon → gemini-4-carbon`). `byId` resolves aliases before lookup and falls back to the offline demo model so stale persisted selections cannot crash startup.

Planned: fetch a signed catalog JSON (Ed25519) with a bundled fallback and user overrides. The app must not require a release to learn about a new checkpoint or retirement.

## Security design

- **Secrets:** AES-256-GCM key generated in AndroidKeyStore, alias `manyfold.secrets.v1`. Packed format is `[ivLength][iv][ciphertext]` in app-private SharedPreferences. `put()` uses `commit()` and returns success; `SecureKeyStore` has no plaintext fallback. Startup readiness checks use `contains()` and never decrypt.
- **Backups:** `allowBackup=false`, `fullBackupContent=false`, and `data_extraction_rules.xml` exclude root/file/database/sharedpref/external from cloud backup and device transfer.
- **Cleartext:** `usesCleartextTraffic=true` exists only for LAN model servers. `LocalEndpoint.validate` allows `http` only for localhost, `*.local`, `*.lan`, `*.home.arpa`, single-label hostnames, RFC1918, link-local, CGNAT/Tailscale and IPv6 ULA/link-local. Cloud adapter URLs are hard-coded HTTPS. The local URL is validated again immediately before the request is built.
- **Network surface:** only `INTERNET` permission. No WebView, no dynamic code loading, no ads/analytics SDK, no exported components besides the launcher activity.
- **Data at rest:** v0.1 conversation JSON is app-private but not separately encrypted. This is documented in SECURITY.md and planned for v0.2 (SQLCipher or equivalent).
- **Persistence:** file writes use a temp file + rename on a single-threaded IO dispatcher to prevent stale-snapshot races.

## Planned architecture changes

| Milestone | Change |
|---|---|
| v0.1.5 | Add OpenAI SIWC OAuth (loopback listener on `127.0.0.1`, PKCE, dynamic client registration, JWKS/ID-token validation, refresh-token rotation) inside the OpenAI adapter behind a build flag. Keep API-key mode untouched. |
| v0.2 | Add optional `:engine-local` module (llama.cpp JNI, arm64-only flavor, GGUF downloader with SHA-256 + foreground notification), replace JSON store with encrypted SQLite, add mDNS/data-store discovery, compare mode. |
| v0.3 | MCP client with per-tool allowlists/approval cards, encrypted export/import, web search/BYO SearXNG, multimodal attachments, baseline profiles. |
| v1.0 | Multi-module split if compile times justify it; no DI framework required. |
