# Manyfold — Product Requirements (v0.1)

Status: approved direction, initial implementation in progress  
Date: 2026-12-18  
Working name: Manyfold (trademark check pending)

## 1. Problem

People who use several AI models — or who run de-Googled Android — have no single polished chat client that:

- works without Google Play Services, Firebase, or an account;
- supports official OpenAI, Anthropic, Google Gemini, and DeepSeek APIs with provider-native behaviour;
- connects to local open-weight models on a LAN or on-device;
- keeps API keys and conversations under the user’s control;
- remains usable on low-end phones with 2 GB RAM and a 192 MB heap limit.

First-party apps are siloed and proprietary. Many third-party clients are cloud-key-only, heavy Electron/Flutter/Compose bundles, or depend on Play Services.

## 2. Target users

1. **Custom-ROM users** on GrapheneOS, CalyxOS, LineageOS, /e/OS, Yaoyoro Project and similar ROMs who avoid GMS and want F-Droid/reproducible builds.
2. **Privacy-conscious power users** who hold their own provider API keys and want local history, no telemetry, and no vendor lock-in.
3. **Low-end phone owners** (1.8–4 GB RAM) where mainstream AI apps are sluggish, large, or unavailable.
4. **Local-model hobbyists** who run Ollama/llama.cpp/vLLM on a PC or home server and want a clean mobile front end.

## 3. Principles

- Local-first, zero-account, no telemetry, no ads.
- Provider-native: preserve reasoning, thinking signatures, citations, tool calls, caching and multimodal input where supported.
- Catalog-driven: model IDs, prices, capabilities, aliases and deprecations come from a signed remote catalog with a bundled fallback.
- Custom-ROM native: no GMS/Firebase/FCM/Play Integrity, minimal permissions, F-Droid and reproducible builds first-class.
- Conservative security: secrets in Android Keystore, explicit tool approvals, no silent cleartext to public hosts.
- One excellent chat experience before breadth.

## 4. v0.1 functional scope

| Area | Requirement | Status |
|---|---|---|
| Chat | Streaming text, stop generation, new chat, retry by resending | Implemented (no explicit retry button yet) |
| Models | Bundled December 2026 catalog across OpenAI, Anthropic, Google, DeepSeek, local and demo | Implemented |
| Providers | OpenAI Responses, Anthropic Messages, Gemini, DeepSeek, generic OpenAI-compatible local, offline demo | Implemented; protocol-tested, live-key verification pending |
| Reasoning | Collapsible reasoning block; reasoning deltas rendered separately from answer | Implemented |
| Code | Fenced code blocks with Copy; lightweight streaming text then formatted settle | Implemented |
| Setup | Model readiness, setup banner, per-provider key management, local URL/token/model config | Implemented |
| Persistence | Conversations stored locally; last 40 kept; selected model and local settings persisted | Implemented (JSON, app-private) |
| History | Bottom sheet with saved chats, open/delete | Implemented |
| Secrets | Android Keystore AES-256-GCM; no plaintext fallback; excluded from backups | Implemented |
| Theme | Light/dark following system; fixed brand palette; no dynamic color | Implemented |
| Demo | Offline simulated stream, clearly labelled as non-AI | Implemented |
| OpenAI plan auth | “Continue with ChatGPT” OSS flow | Planned v0.1.5 |
| Attachments | Images/PDFs | Not in v0.1 |
| Local on-device engine | llama.cpp / Gemma 4 E2B/E4B | Planned v0.2 |

## 5. Non-functional requirements

- **Memory:** release PSS ≤ 64 MB on the 2 GB Redmi 9AT after a demo conversation; no native heap growth. Measured 45–52 MB.
- **APK size:** release APK ≤ 5 MB. Measured 1.47 MB.
- **Startup:** cold start ≤ 2 s on Redmi 9AT; hot launch < 200 ms. Measured 1.37–1.56 s cold, ~100 ms hot.
- **Scrolling:** ≤ 10% janky frames on a long chat. Measured 4.2%.
- **Streaming:** UI deltas throttled to ~20 fps; only the streaming leaf recomposes.
- **Privacy:** zero network calls unless the user sends a message to a non-demo model; no analytics; no ads.
- **Compatibility:** minSdk 26, target/latest compile SDK at build time; arm64 and armeabi-v7a supported for the base app (no native libs yet).
- **Permissions:** only `INTERNET` in v0.1.

## 6. Provider authentication decisions

| Provider | v0.1 | Next |
|---|---|---|
| OpenAI | API key via Responses API | Add Sign in with ChatGPT OAuth for open-source apps (preview): dynamic client registration, PKCE, loopback callback, `store:false`, `stream:true`, feature-flagged adapter |
| Anthropic | Claude Platform API key | Keep API keys only; do not implement Claude.ai subscription OAuth |
| Google | AI Studio Gemini API key | Free-tier indicator and cost estimator; optional Live API later |
| DeepSeek | API key, `deepseek-flash` default | Off-peak cost awareness |
| Local | Base URL + optional bearer token | mDNS discovery, model listing from `/v1/models` |

Details: [AUTH_AND_PROVIDERS.md](AUTH_AND_PROVIDERS.md).

## 7. Deliberately not in v0.1

- On-device inference (large native footprint; needs its own performance pass).
- Realtime voice or video calls.
- Autonomous computer-use, phone automation, or background agents.
- Image/video generation.
- Cloud accounts, sync service, or plugin store.
- Automatic model routing or “compare all models” fan-out.
- Conversation encryption at rest beyond app sandbox/OS file encryption (planned).

## 8. Success criteria for v0.1

- Builds reproducibly with the documented stable toolchain; unit tests and Android Lint pass.
- Installs and runs on the Redmi 9AT (Android 14, 2 GB) without crashes in the flows: first launch, demo stream, stop mid-stream, model switch, setup banner, save/remove key, history, relaunch, light/dark switch.
- All listed providers produce a streaming response with a real API key (to be verified before tagging a public release).
- No GMS/Play Services dependency; no analytics or ads; network security policy enforced in code.

## 9. Roadmap

See README. Milestones: v0.1.5 OpenAI plan auth + live integration tests; v0.2 on-device engine, encrypted DB, LAN discovery, compare mode; v0.3 MCP/search/export/rich media; v1.0 baseline profiles, security review, signed reproducible releases.

## 10. Open questions

- Final product/repo name and brand (working title “Manyfold”).
- Minimum device tier for on-device models: likely arm64, Android 10+, 6 GB RAM, with Gemma 4 E2B/E4B as first-class and 12B as experimental.
- Whether to ship a separate arm64-only local-engine flavor to keep the base APK tiny.
- F-Droid inclusion timing: after v0.1.5 live-key verification and stable metadata.
- Backup/export format: encrypted JSON archive vs encrypted SQLite file.
