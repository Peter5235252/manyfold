# Provider authentication notes

Checked 2026-12-18. This file records what Manyfold should implement and what it must not do.

## OpenAI

### Mode A — API key (implemented in v0.1)

- Base: `https://api.openai.com/v1/responses`
- Header: `Authorization: Bearer <API key>`
- Body: `model`, `input` array, `store: false`, `stream: true`.
- API keys are created in the OpenAI Platform dashboard and billed separately from ChatGPT plans.

### Mode B — Sign in with ChatGPT for open-source apps (planned, preview)

OpenAI documents a plan-usage flow specifically for **open-source and locally hosted apps**. Eligible ChatGPT Go / Plus / Pro / Business users can apply their plan allowance to eligible Responses API requests in the app. This is the single most important onboarding opportunity for a FOSS, local-first client.

Key facts from the official docs:

- **Dynamic client registration for OSS clients:** first authorization uses `client_id=dynamic_agent_client`, `agent_name_hint`, and a persistent `ext_agent_host_id`. The callback returns an issued `client_id` (for example `oaiapp_…`) which is stored per ChatGPT account and reused for later sign-ins. No client secret or partner API key is required for this flow.
- **OAuth:** authorization endpoint `https://auth.openai.com/api/accounts/authorize`; scopes `openid profile email offline_access resource.invoke chatgpt.tokens.use.direct`; resource `https://api.openai.com/v1`; PKCE `S256`; fresh `state` and `nonce`; loopback callback on `127.0.0.1` (not `localhost`), same host/path across attempts. For mobile apps, open the system browser (Chrome Custom Tabs), never an embedded WebView.
- **Token exchange:** `POST https://auth.openai.com/api/accounts/oauth/token` with the issued client ID, code, PKCE verifier, same redirect URI and resource.
- **Validate before use:** verify the ID token signature against OpenAI JWKS, issuer, audience (issued client ID), expiry and nonce; check granted scopes contain `chatgpt.tokens.use.direct`. Handle rotating refresh tokens atomically.
- **Inference requirements:** only `POST https://api.openai.com/v1/responses`; `store:false`, `stream:true`; full history sent in `input`; no `previous_response_id`; do not send `background`, `conversation`, `max_output_tokens`, `max_tool_calls`, `metadata`, `moderation`, `multi_agent`, `prompt`, `prompt_cache_retention`, `safety_identifier`, `temperature`, `top_logprobs`, `top_p`, `truncation`, `user`. System context uses `instructions` or developer messages, not `{type:"message", role:"system"}`.
- **Limitations:** audio/video input, Files upload API, transcription, image generation, file search, Code Interpreter, native computer use, hosted MCP/connectors and `tool_search` are not supported in this flow. Supported tools: function/custom tools grouped in namespaces or `additional_tools`; web search subject to model/account policy.
- **Errors:** handle `subscription_sharing_user_not_eligible` (403), `subscription_sharing_usage_limit_exceeded` (429), `subscription_sharing_usage_unavailable` (503), `subscription_sharing_unsupported_capability` (400), `subscription_sharing_route_not_supported` (403), `subscription_sharing_invalid_user` (401) with distinct recovery; link to `https://chatgpt.com/settings/usage` on limit errors.
- **UI:** follow OpenAI’s UI/UX guidelines — “Continue with ChatGPT” label, a one-time “You’re using your ChatGPT plan” notice, “Using ChatGPT plan” near the composer/model selector, “Manage usage” link, and a usage-limit state that preserves ChatGPT branding. Use approved sign-in button assets.

**Important caveats:** this is a preview and can change. Paid or remotely hosted apps are not covered by the OSS flow (OpenAI has a separate interest form). Keep SIWC behind a feature flag and never make it the only OpenAI path. The regular API-key adapter stays the baseline.

Sources: [SIWC overview](https://developers.openai.com/siwc), [OSS overview](https://developers.openai.com/siwc/token-sharing-open-source), [registration & sign-in](https://developers.openai.com/siwc/token-sharing-open-source/sign-in), [models & inference](https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference), [preview limitations](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations), [UI/UX guidelines](https://developers.openai.com/siwc/ui-ux-guidelines), [errors & recovery](https://developers.openai.com/siwc/token-sharing-open-source/errors-and-recovery), [native mobile notes](https://developers.openai.com/siwc/native-mobile).

## Anthropic

- v0.1 uses the Claude Platform **API key** (`x-api-key` header) against `https://api.anthropic.com/v1/messages`.
- Do **not** ask users to sign in with Claude.ai or route Claude Free/Pro/Max subscription OAuth through the app. Anthropic’s policy restricts subscription OAuth to ordinary use inside its own apps and Claude Code; third-party subscription access has been blocked since 2026.
- If Claude Code legal/compliance docs describe a permitted third-party path in the future, revisit with a written policy check before implementing.
- Required headers: `x-api-key`, `anthropic-version: 2023-06-01`, `content-type: application/json`.
- v0.1 leaves thinking/effort at API defaults. When adding controls, use effort levels (`medium`, `high`, `xhigh`, `max` as supported per model) and preserve thinking blocks/signatures in history for multi-turn tool use.

## Google Gemini

- API key from Google AI Studio, sent as `x-goog-api-key`.
- v0.1 uses `POST https://generativelanguage.googleapis.com/v1beta/models/{model}:streamGenerateContent?alt=sse`.
- Free tier: Hydrogen is free of charge, but free-tier content may be used to improve Google products. Carbon and Neon are paid-only. Surface this clearly in the UI (the catalog note mentions it).
- Gemini 4 Argon is retired; never send `gemini-4-argon`. Use `gemini-4-carbon` or `gemini-4-neon`.
- Thought parts arrive as parts with `thought: true`; v0.1 maps them to the reasoning block. Thought signatures must be preserved for function calling in a later milestone.
- Live API models (`gemini-live-1`, `gemini-4-live`, etc.) use WebSocket/WebRTC and are out of scope for v0.1.

## DeepSeek

- API key, `Authorization: Bearer`.
- `POST https://api.deepseek.com/chat/completions` (OpenAI-compatible) with `deepseek-flash` (DeepSeek-V4.1-Flash-1214) or `deepseek-v4-pro`.
- Thinking is enabled by default; deltas carry `reasoning_content` separately from `content`. v0.1 parses both.
- Off-peak pricing is half of peak (peak: 01:00–04:00 and 06:00–10:00 UTC, Mon–Fri, excluding Chinese public holidays).
- DeepSeek also offers Responses and Anthropic-format endpoints; v0.1 uses Chat Completions for both hosted DeepSeek and local servers to share one tested parser.

## Server-side web search

When the in-app **Web search** toggle is on (default), Manyfold adds the provider's server-side search tool; no client tool loop or extra API key is required. Each provider's query/source output is normalized into `SearchSource(url, title, snippet)` and shown as a source card.

- **OpenAI:** Responses tool `{"type":"web_search","search_context_size":"medium"}` plus `include:["web_search_call.action.sources"]`; citations arrive in `url_citation` annotations.
- **Anthropic:** `tools:[{"type":"web_search_20250305","name":"web_search","max_uses":4}]` with `anthropic-version: 2026-10-21`; sources come from `web_search_tool_result` and citation deltas. Web search is billed by Anthropic per 1,000 searches in addition to tokens.
- **Google:** `tools:[{"google_search":{}}]`; sources come from `groundingMetadata.groundingChunks[].web`. On Gemini 3+ billing is per search query (5,000 free/month shared, then $14/1,000) with a 1,500 requests/day default cap.
- **DeepSeek:** when Model tools is off, `tools:[{"type":"deepseek_web_search","name":"deepseek_web_search"}]` on `deepseek-flash` (not billed beyond token usage). When client function tools are active, DeepSeek’s server deep-thinking search hides them, so the app instead exposes a client `web_search` tool backed by `POST https://api.deepseek.com/v1/tools/search` (DeepSeek Search API, billed per successful request; requires the DeepSeek API key). The legacy `deepseek-v4-pro` model does not get provider-native web search.
- **Local OpenAI-compatible servers / Demo:** no native search. Demo emits a clearly simulated search for UI testing; local servers show no web-search guidance and the toggle has no effect there.

History note: Manyfold sends only the visible text/tool history back on later turns, not provider-side encrypted search/thinking blocks. Server-side search on each turn is therefore handled fresh by the provider (Anthropic's `pause_turn` continuation and DeepSeek's encrypted read-link signatures are not implemented yet).

Sources: [OpenAI web search guide](https://developers.openai.com/api/docs/guides/tools-web-search), [Anthropic web search tool](https://platform.claude.com/docs/en/agents-and-tools/tool-use/web-search-tool), [Gemini grounding with Google Search](https://ai.google.dev/gemini-api/docs/google-search), [DeepSeek web tools](https://api-docs.deepseek.com/guides/web_tools).

## GitHub authentication

- Current UI: paste a GitHub personal access token; it is validated with `GET /user`, stored via `SecureKeyStore` (AES-256-GCM Android Keystore), and never logged. Classic tokens need `repo` (or `public_repo` for public-only) and `read:user`; fine-grained tokens need read access for contents, issues, pull requests and actions metadata/logs.
- `GitHubClient.deviceCode` / `pollDeviceToken` implement GitHub OAuth Device Flow (`POST https://github.com/login/device/code`, `POST https://github.com/login/oauth/access_token` with `grant_type=urn:ietf:params:oauth:grant-type:device_code`) for an OAuth app client ID. A client ID is public and not a secret; once a Manyfold OAuth app is registered, the device-flow UI can be enabled without a server or client secret. Until then, token connect is the working path.

## Client-side tool calling and attachments

- Provider-native function tools are added only when **Model tools** is on: OpenAI Responses `tools:[{type:function,name,description,parameters}]`; Anthropic `tools` with `input_schema`; Gemini `functionDeclarations`; DeepSeek/local Chat Completions `tools` with `{type:function,function:{...}}`. Server-side web-search tools are appended alongside.
- Tool results are sent as OpenAI `function_call_output`, Anthropic `tool_result`, Gemini `functionResponse`, and Chat Completions role `tool` with `tool_call_id`.
- Attachments: OpenAI `input_image`/`input_file`; Anthropic image/document blocks; Gemini `inline_data`; DeepSeek/local `image_url` data URLs (PDF pages rendered as images via Android `PdfRenderer` when no native PDF block exists). Text/Office/GitHub context is extracted or composed locally and appended as labelled text.

## Reasoning effort parameters

- **OpenAI Responses:** `reasoning: {"effort": "..."}`. GPT-6.3 Astra and GPT-6.2 Sol refuse `none`; GPT-6.1 Terra and GPT-6 Luna accept `none`; all support `low`/`medium`/`high`/`xhigh`/`max`.
- **Anthropic Messages:** `output_config: {"effort": "low|medium|high|xhigh|max"}` (API version `2026-10-21`). Fable 5.2 and Opus 5.5 always think; Haiku/Opus default to `medium`, others `high`.
- **Gemini `generateContent`:** `generationConfig.thinkingConfig.thinkingLevel`. Gemini 4 Carbon supports `low`/`medium`/`high`; Neon and Hydrogen add `xhigh`.
- **DeepSeek Chat Completions:** `reasoning_effort` with `none`/`low`/`high`/`max` (other aliases map to the nearest supported level; default `high`).

## Local OpenAI-compatible servers

- Base URL examples: `http://192.168.1.50:11434` (Ollama), `http://192.168.1.50:8080` (llama.cpp server), `http://192.168.1.50:1234` (LM Studio), `http://gpu-box:8000` (vLLM).
- Manyfold normalizes the URL to `<base>/v1/chat/completions`; a base ending in `/v1` or a full `/chat/completions` path is accepted.
- Optional bearer token is stored encrypted like an API key.
- **Cleartext policy:** HTTP is accepted only for localhost, `*.local`, `*.lan`, `*.home.arpa`, single-label hostnames, RFC 1918 ranges, link-local, CGNAT/Tailscale (`100.64.0.0/10`), IPv6 ULA (`fc00::/7`) and link-local (`fe80::/10`). Public hosts require HTTPS. Validation runs when saving settings and again when building the request.
- Android’s manifest allows cleartext at the process level because the system cannot whitelist dynamic LAN IPs; the application-layer `LocalEndpoint.validate` call is the enforcement point. A future `networkSecurityConfig` plus per-server approval can tighten this further.
- Android 17+ local-network permission requirements should be checked when targeting newer SDKs; v0.1 has only `INTERNET`.

## What is explicitly out of bounds

- Reverse-engineered consumer endpoints (ChatGPT backend-api, Claude.ai web endpoints).
- Extracting or reusing session cookies or OAuth tokens from first-party apps.
- Sharing or proxying user API keys through a Manyfold-operated server.
- Routing paid-plan usage through unofficial endpoints.
