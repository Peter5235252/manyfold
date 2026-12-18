# Architecture

## Overview

Manyfold is a single Android module with manual dependency wiring, plus a zero-dependency Python companion in `desktop/`. Avoiding Hilt, Navigation Compose, Room, kotlinx.serialization and WorkManager keeps the release APK around 2.5 MB and avoids class-loading work on 2 GB devices. CameraX 1.7.0 and ZXing core 3.5.4 are included only for the on-demand QR scanner.

```text
MainActivity (edge-to-edge Compose, manyfold://pair deep link)
   └── ManyfoldApp
        ├── ChatScreen ── MessageList (reverse LazyColumn)
        │                  ├── StreamingBody (reads StreamingTextState only)
        │                  ├── settled replies / tool results
        │                  └── CommandApprovalCard (Run / Cancel)
        ├── HistorySheet / ModelPickerSheet
        ├── SettingsScreen ── provider key cards, Local card, Desktop row
        ├── DesktopScreen ── pairing, Shell commands switch, Test, Forget
        └── QrScannerScreen (CameraX preview + ZXing core, lazy-loaded)
                 │
                 ▼
          ChatViewModel (StateFlow<ChatUiState>)
             ├── SettingsStore ── SecureKeyStore (Android Keystore AES-256-GCM)
             ├── ConversationStore (app-private JSON, atomic replace)
             ├── ProviderRegistry (OpenAI, Anthropic, Gemini, DeepSeek-compatible, local, Demo)
             └── DesktopClient (pinned HTTPS, pair/exec/health)

desktop/manyfold_desktop.py (PC, Python stdlib + openssl + qrencode)
   └── HTTPS server on :8765 ── /v1/health, /v1/pair, /v1/exec
```

## Chat data flow

1. **Send:** `ChatViewModel.onSend` validates setup, appends a user message + empty assistant placeholder, cancels any old pending command cards, resets `StreamingTextState`, and starts one `streamJob`.
2. **Request:** on `Dispatchers.IO` the ViewModel reads the provider secret from Keystore, builds `ProviderRequest` (last 24 messages, max 160k chars, optional `systemPrompt`), and gets a provider from `ProviderRegistry`. The provider adapters map `Role.ASSISTANT` to assistant/model and everything else (including `Role.TOOL`) to a user-like turn using `ChatMessage.providerContent()`.
3. **Stream:** adapters return `Flow<ProviderEvent>` (`TextDelta`, `ReasoningDelta`, `Done`). OkHttp calls execute on `Dispatchers.IO`; cancelling the flow cancels the call. SSE parsing uses `SseAccumulator`.
4. **Render deltas:** at most every 50 ms the collector writes `StreamingTextState.content` / `.reasoning`. These are snapshot states read only by `StreamingBody`; no `ChatUiState`, conversation list, top bar or composer is invalidated per token.
5. **Finish:** `finishAssistantMessage` commits content/reasoning once, persists, and if the desktop tool is enabled and the reply is error-free, extracts `desktop-exec` blocks into `PendingCommand` entries attached to that assistant message. The settled message hides those blocks behind the approval card.
6. **Settle:** the rich renderer shows collapsible reasoning, fenced code blocks with Copy, `SelectionContainer`, tool-result cards and command cards.

### Markdown rendering

Settled assistant replies are parsed by `MarkdownParser.kt` (pure Kotlin, no library):

- Blocks: ATX/setext headings, paragraphs, fenced code (``` / ~~~), GFM pipe tables with `:---`/`:---:`/`---:` alignment, ordered/unordered/task lists with nested indentation, blockquotes, GitHub callouts (`> [!NOTE]` etc.), thematic breaks.
- Tables split rows on unescaped pipes outside inline-code spans (`\|` and `` `a|b` `` stay in one cell). `computeColumnWidths` caps columns at 72–220 dp from visible text length, stretches narrow tables to the viewport and lets wide tables scroll horizontally.
- Inline parser (`buildInlineMarkdown`) returns `AnnotatedString`: bold, italic, bold-italic, strikethrough, inline code, `[label](url)`, `<autolink>` and bare http(s) URLs. Only http/https/mailto links become `LinkAnnotation.Url`; labels are never re-linkified. Underscores inside identifiers (snake_case) are left alone, escapes and unmatched markers stay literal, and recursion depth is bounded.
- `MarkdownRenderer.kt` maps blocks to Compose: heading hierarchy with dividers under H1/H2, primary-tinted ordered markers, custom Canvas task checkboxes, quote bars, tinted callouts, zebra-striped table rows with aligned cells, and fenced code blocks with Copy plus a lightweight tokenizer (keywords, strings, comments, numbers) for Kotlin/Java/Python/JS/TS/Bash/Go/Rust/SQL/JSON/C-like languages.
- **Streaming stays plain:** `StreamingBody` still renders one `Text` while tokens arrive. Parsing/rendering happens once at settle and results are remembered, keeping the 2 GB device performance path unchanged.

### Reverse message layout

`MessageList` uses `LazyColumn(reverseLayout = true)` with `messages.asReversed()`. Index 0 is the newest item above the composer. Growing streaming text stays anchored without per-token scroll calls. `ChatScreen` scrolls to index 0 only when the conversation changes or a message is added while the user is near the bottom.

## Desktop bridge

### Pairing

1. The agent creates `~/.config/manyfold-desktop/` (mode 700), a self-signed certificate/key (OpenSSL, key mode 600), a random 256-bit pairing token, and a 32-byte device token per successful pairing.
2. Pairing data: `{"v":1,"name":"…","urls":["https://LAN:8765","https://Tailscale:8765"],"pt":"…","fp":"<sha256 leaf cert>"}`. It is base64url-encoded into `manyfold://pair?d=…` for the QR code and deep link.
3. The QR is shown with `qrencode` (ANSI in the terminal + `pairing.svg`) and consumed after one successful pairing; it expires after 10 minutes.
4. Android parses the payload in `DesktopPairingCodec`, builds an OkHttp client whose `X509TrustManager` checks the leaf certificate DER SHA-256 equals `fp`, and disables hostname verification because identity is the pinned key. `POST /v1/pair` is tried against each URL in order (LAN, then Tailscale).
5. On success, the app saves `name`, `urls` (working URL first), `fp`, `device_id` and the raw device token inside `SecureKeyStore`; non-secret name/URL are mirrored in prefs for startup display without decryption.
6. The desktop stores only `sha256(device_token)` in `devices.json` (mode 600).

### Command approval loop

1. `desktopSystemPrompt()` returns the tool prompt only when a desktop is paired, Shell commands is on, and a request is generated. The prompt tells the model to emit at most one fenced `desktop-exec` block per reply; the user must approve it.
2. On stream finish (not per token), `finishAssistantMessage` extracts up to two `desktop-exec` blocks (≤ 2000 chars each) and appends `PendingCommand` records to `ChatUiState`.
3. `CommandApprovalCard` shows command text + **Cancel** / **Run**. No code path calls `approveCommand` automatically.
4. **Run:** `approveCommand` marks the command RUNNING, decrypts the pairing on IO, calls `DesktopClient.exec` (`POST /v1/exec`, Bearer device token, pinned TLS). On success the command becomes DONE with exit code; on transport/auth error it becomes FAILED with a short message.
5. **Tool result:** `startToolContinuation` appends a `Role.TOOL` message (`content` = clipped output, `exitCode`, `toolName="desktop-exec"`) and a new assistant placeholder to the conversation, then launches the provider again with the same system prompt. The provider maps the tool message to a user-side turn (`providerContent()`).
6. The follow-up reply may itself request another command, repeating the loop. **Cancel** marks the command CANCELLED and does not send anything to the model.
7. Pending cards are in-memory only; after a restart the assistant message still contains the `desktop-exec` block, rendered as a normal code block for manual use.

### Desktop agent endpoints

| Endpoint | Auth | Purpose |
|---|---|---|
| `GET /v1/health` | none | Service name/version; used by **Test** |
| `POST /v1/pair` | single-use pairing token | Returns device ID + raw device token once; stores only token hash |
| `POST /v1/exec` | Bearer device token | Runs `/bin/bash -lc <command>` in `--workdir` as the invoking user, `start_new_session=True`, process-group kill on timeout; returns exit code, stdout, stderr, timed_out, duration_ms |

Limits: 8 KB request bodies, 4,000-char commands, timeout 1–300 s (default 60), 16,000-char stdout/stderr clips each on the desktop, 6,000-char combined clip in the app. Agent logs only `exec device=<id> exit=<code> duration_ms=<ms> timed_out=<bool>`.

## QR scanner

`QrScannerScreen` requests `CAMERA` at runtime, binds a CameraX `Preview` + `ImageAnalysis` (keep-only-latest) to the lifecycle, and decodes the Y plane with ZXing `MultiFormatReader` (`QR_CODE`, `TRY_HARDER`). Frames are repacked to a contiguous row-major luminance buffer to handle row stride padding. Analysis is throttled (120 ms) and stops after the first successful scan. CameraX is initialized only on this screen and unbound/shut down on dispose. No Play Services or ML Kit.

## System prompt, date/time and caching

`SystemPrompt.kt` builds the prompt shared by every adapter and every generation (including tool continuations). The very first line is always:

```text
Current date and time: Friday, 18 December 2026, 13:00 (afternoon; Europe/Budapest, UTC+01:00).
```

The timestamp is truncated to the start of the hour (`now.truncatedTo(ChronoUnit.HOURS)`), so it is byte-stable for an hour and provider prompt caches keep hitting; computing it at request time rolls it over at `14:00` without any timer. It is followed by guidance that the value is authoritative (from the device clock), to treat the date/hour as current, never describe dates on or before today as future events, not to question or caveat the date/clock unless the user asks about clock reliability, and a reply-style guardrail to answer directly without straw-man, “what it is not”, or “strip away the hype” framing, then optional web-search instructions (only when the selected provider/model supports search and the toggle is on) and optional desktop-tool instructions. Adapters place it in OpenAI `instructions`, Anthropic `system`, Gemini `systemInstruction`, and the leading `system` message for DeepSeek/local; the Demo provider ignores it except for detecting desktop mode.

## Web search

Web search is **provider-native** — the app declares the provider's server tool; no search proxy or extra API key is involved:

| Provider | Request addition | Streaming/response parsing |
|---|---|---|
| OpenAI Responses | `tools: [{"type":"web_search","search_context_size":"medium"}]`, `include: ["web_search_call.action.sources"]` | `response.output_item.added/done` for `web_search_call` (queries, sources, active), `response.output_text.annotation.added` (`url_citation`), and final `response.completed.output` (web_search_call sources + message annotations) |
| Anthropic Messages (API version `2026-10-21`) | `tools: [{"type":"web_search_20250305","name":"web_search","max_uses":4}]` | `server_tool_use` block starts the live state; `input_json_delta` exposes the query when complete; `web_search_tool_result` provides URLs/titles; `citations_delta` adds `web_search_result_location` sources |
| Gemini | `tools: [{"google_search":{}}]` | `groundingMetadata.webSearchQueries` + `groundingChunks[].web` (deduped by URI) |
| DeepSeek (V4.1 Flash only) | Chat Completions `tools: [{"type":"deepseek_web_search","name":"deepseek_web_search"}]` | `choices[].server_tool_event` (`call_started`/`call_completed`), final `delta.server_tool_calls[].calls[]` (action queries + sources/page) and `delta.annotations[]` (`url_citation`) |
| Demo | none | Emits a clearly simulated `Search` event with two sample HTTPS sources when web search is on |
| Local OpenAI-compatible | not supported | — |

Adapters emit incremental `ProviderEvent.Search(queries, sources, active)` events. `ChatViewModel.runGeneration` merges queries/sources (ordered, deduped by URL) into `StreamingTextState` so the live card updates without touching `ChatUiState`; on settle the same lists are stored on the assistant `ChatMessage` (persisted in `conversations.json`) and rendered by `SearchSummaryCard` above the answer. `SearchSummaryCard` shows the query, source count, up to four numbered clickable source rows (http/https only via `LocalUriHandler`) and a **Show all N sources** toggle.

Tool-call reliability: `desktop-exec` fences are recognized with `desktop-exec`, `desktop_exec` and `desktop-exec-command` tags, a leading `$ ` is stripped, the prompt forbids alternate JSON/XML syntax, and failed desktop commands now expose **Retry** (re-runs the same approved command) and **Dismiss** in the card. Pending approval state remains in memory only.

## Visual system

The visual refresh is static and dependency-free: full Material 3 surface-container palette, graded `BrandMark`, tinted `ProviderBadge` tiles in the top bar, picker, settings and message labels, gradient user bubbles and send button, soft radial empty-state glow, layered `surfaceContainerLow/High/Highest` cards, terminal/globe/tool badges, richer reasoning cards, Markdown tables/callouts and search cards. No blur, large bitmaps, animated backgrounds or dynamic color are used; streaming still renders one plain `Text`.

## Provider-native tool calling

`ProviderRequest.tools` carries `ToolSpec` definitions (GitHub reads, safe `fetch_url`, native `desktop_exec`, plus there is a read-only client `web_search` for DeepSeek when client tools are active). Each adapter maps them to its native schema: OpenAI Responses function tools, Anthropic `tools` (`input_schema`), Gemini `functionDeclarations` (Gemini schema sanitizer strips `additionalProperties` and other unsupported JSON-Schema keywords), and Chat Completions `tools` for DeepSeek/local. Server-side web search entries are appended alongside client tools when enabled, except DeepSeek: its server deep-thinking search hides client function tools when mixed, so with client tools enabled DeepSeek uses the standalone Search API behind the client `web_search` tool; when Model tools is off it falls back to `deepseek_web_search`. Search results feed both the tool result card and the assistant message’s search queries/sources card. Adapters emit `ProviderEvent.ToolCallRequested(ToolCall(id, name, arguments))`; `ChatViewModel` runs read-only tools on `Dispatchers.IO` (max 4 tool rounds), appends `Role.TOOL` messages carrying `toolCallId`/`toolName`/`isError`, persists them, and starts a continuation generation. Assistant messages store `toolCalls` and map back to native `function_call` / `tool_use` / `functionCall` / `tool_calls` items; tool results map to `function_call_output` / `tool_result` / `functionResponse` / role `tool`. DeepSeek reasoning is included as `reasoning_content` on tool-call assistant turns. Read-only tools are gated by Settings → Model tools; GitHub tools additionally require a connected account and its toggle. `fetch_url` resolves DNS and rejects loopback/private/link-local/CGNAT/ULA hosts on every redirect. When a desktop is paired and shell commands are enabled, a native `desktop_exec` write tool is also exposed: the tool loop intercepts it, creates a `PendingCommand` with its `toolCallId`, and waits for explicit Run/Cancel; Run executes on the paired desktop and appends a matching tool result, Cancel appends a cancellation result. The system prompt instructs models to use `desktop_exec` (not `fetch_url`/web search) for the user’s own computer. Legacy `desktop-exec` text blocks remain approval-gated for fallback. Before every request `sanitizeToolHistory` drops unmatched assistant tool calls and orphan tool results (healing older broken chats), and after `MAX_TOOL_ITERATIONS` the loop appends a tool-budget error result and does one final no-tool generation so history always ends validly.

## Reasoning effort

`ModelSpec.reasoningEfforts` lists each model’s officially supported values; `SettingsStore` persists the choice per model (`reasoning_effort_<modelId>`) and validates it against the catalog. `ProviderRequest.reasoningEffort` maps to: OpenAI Responses `reasoning: {effort}`, Anthropic Messages `output_config: {effort}`, Gemini `generationConfig.thinkingConfig.thinkingLevel`, and DeepSeek Chat Completions `reasoning_effort`. Omitted means the provider default. Local and Demo expose no dial. The chat screen shows a compact reasoning chip that opens a bottom-sheet picker listing Default plus the model’s supported levels with short descriptions. Verified values/sources are in `docs/MODEL_CATALOG.md`.

## Attachments

`AttachmentStore` imports SAF/share URIs into `filesDir/attachments` on IO with per-type caps. Images are sampled with `BitmapFactory` (`inSampleSize`), EXIF-rotated, scaled to ≤1568 px, re-encoded as JPEG (84 quality downward) which strips metadata, and capped at 4 MB. PDFs are capped at 10 MB; `PdfRenderer` records page count and renders a small first-page preview. Office `.docx/.xlsx/.pptx` files are unzipped with size limits and parsed with the platform DOM parser (DTD/external entities disabled) by `OfficeExtractor`; text is capped at 60k chars. Text/code files are capped at 512 KB read and 60k chars. `ChatMessage.attachments` stores metadata/paths in JSON v2; request trimming keeps full files on at most the two newest user turns and ≤12 MB, replacing older files with a marker. Provider mapping: OpenAI `input_image` (data URL) and `input_file` (base64 PDF); Anthropic `image`/`document` base64 blocks; Gemini `inline_data`; DeepSeek/local OpenAI-compatible `image_url` data URLs (PDF pages rendered to JPEG via `PdfRenderer` when unsupported natively); text/Office/GitHub contexts are appended as labelled text for every provider.

## GitHub read-first integration

`GitHubClient` (OkHttp + org.json) implements user/repos/issues/pulls/comments/contents/readme/tree/search/workflow-runs/logs and PR diff calls. `GitHubJson` holds pure parsers for unit tests. Device-flow endpoints (`deviceCode`/`pollDeviceToken`) are implemented for a registered OAuth client ID; the current UI connects with a token validated via `GET /user` and stored encrypted in `SecureKeyStore`. `GitHubScreen` provides account/repo filter, repo README/issues/PRs, issue/PR detail with comments and diff, and attaches repo/issue/PR context into the composer as a `GITHUB` attachment. GitHub read tools are exposed to models through the tool runtime; no write endpoints are called.

## Canonical types

- `ChatMessage(id, role[USER|ASSISTANT|TOOL], content, reasoning, modelId, createdAt, isError, toolName?, exitCode?)`
- `Conversation(id, title, modelId, messages, updatedAt)`
- `ProviderRequest(model, messages, apiKey, localBaseUrl?, localModel?, systemPrompt?)`
- `ProviderEvent.TextDelta | ReasoningDelta | Done`
- `PendingCommand(id, conversationId, messageId, command, state[PENDING|RUNNING|DONE|FAILED|CANCELLED], exitCode?, error?)`
- `DesktopPairingPayload`, `DesktopPairing`, `DesktopExecResult`

v0.2 still handles text/reasoning only for provider-native features. Provider continuation tokens (Anthropic thinking signatures, Gemini thought signatures, OpenAI reasoning items) are not persisted yet; native function/tool calling is future work. The `desktop-exec` block protocol is provider-agnostic and works with every adapter today.

## Provider adapters

| Adapter | Endpoint | System prompt | Tool result mapping |
|---|---|---|---|
| OpenAI | `https://api.openai.com/v1/responses` | `instructions` | role `user`, prefixed content |
| Anthropic | `https://api.anthropic.com/v1/messages` | top-level `system` | role `user`, prefixed content |
| Gemini | `…/v1beta/models/{model}:streamGenerateContent?alt=sse` | `systemInstruction.parts[].text` | role `user`, prefixed content |
| DeepSeek | `https://api.deepseek.com/chat/completions` | leading `system` message | role `user`, prefixed content |
| Local | `<base>/v1/chat/completions` | leading `system` message | role `user`, prefixed content |
| Demo | none | detects `desktop-exec` in prompt | emits `uname -sm`, then acknowledges a TOOL result |

### Stream-field null safety

All adapters and stored-data readers use `JSONObject.optText(name)` (`data/JsonExt.kt`) instead of `optString`. `org.json`'s `optString` returns the literal text `"null"` for a field whose JSON value is `null`; DeepSeek (and some local servers) send `"content": null` on reasoning deltas and `"reasoning_content": null` on answer deltas. Those literals previously appeared as long `nullnullnull…` prefixes in replies. `ConversationStore` also strips boundary runs of repeated `null` from messages saved by affected builds when loading, leaving ordinary uses of the word “null” intact. Regression tests cover DeepSeek, OpenAI Responses, Anthropic, Gemini and the legacy cleanup.

## Catalog

`ConversationStore` writes schema version 2 with additive `attachments`, `toolCalls`, and `toolCallId` fields; older v1 files load unchanged.

`ModelCatalog` is a terse bundled snapshot (`AS_OF = 2026-12-18`): `ModelSpec(id, provider, displayName, meta, setup)` and `deprecatedAliases` (`gemini-4-argon → gemini-4-carbon`). The UI shows only name + one short meta line; dates, prices context and release notes live in `docs/MODEL_CATALOG.md`. A signed remote catalog remains planned.

## Security design

- **Secrets:** AES-256-GCM key in AndroidKeyStore (`manyfold.secrets.v1`); ciphertext + IV in app-private SharedPreferences; no plaintext fallback; `commit()` checked. `contains()` presence checks avoid Keystore work at startup. Desktop pairing JSON is encrypted with the same store.
- **Backups:** `allowBackup=false`, `fullBackupContent=false`, `data_extraction_rules.xml` excludes all domains from cloud backup and device transfer.
- **Transport:** cloud adapters use hard-coded HTTPS; desktop bridge uses pinned self-signed HTTPS (leaf SHA-256 from QR); local OpenAI-compatible servers may use HTTP only for private/local hosts (`LocalEndpoint.validate`, repeated at request time).
- **Permissions:** `INTERNET`, optional `CAMERA`; camera marked non-required. No storage, location, contacts, microphone or notification permissions.
- **Exported components:** launcher activity only; it handles the `manyfold://pair` VIEW intent and passes the URI directly to the pairing parser.
- **Data at rest:** conversation JSON is app-private, not separately encrypted yet; documented in SECURITY.md.

## Planned changes

| Milestone | Change |
|---|---|
| Next | Native provider tool calling in addition to `desktop-exec`; desktop file transfer/screenshots; certificate rotation/revocation CLI; encrypted SQLite store; OpenAI SIWC OAuth for OSS apps behind a flag. |
| v0.3 | Optional `:engine-local` llama.cpp module (arm64 flavor, GGUF downloader with SHA-256, foreground notification), mDNS discovery, MCP client with approvals, baseline profiles/Macrobenchmark. |
| v1.0 | Multi-module split only if compile times justify; signed reproducible releases + F-Droid metadata. |
