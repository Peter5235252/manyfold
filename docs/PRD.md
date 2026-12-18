# Manyfold — Product Requirements (v0.2)

Status: implemented initial desktop bridge and minimalist UI  
Date: 2026-12-18  
Working name: Manyfold (trademark check pending)  
License: GPL-3.0-only

## 1. Problem

People who use several AI models — or who run de-Googled Android — have no single polished chat client that:

- works without Google Play Services, Firebase, or an account;
- supports official OpenAI, Anthropic, Gemini and DeepSeek APIs with provider-native behaviour;
- connects to local open-weight models and a user’s own PC;
- keeps API keys, pairing secrets and conversations under the user’s control;
- stays usable on phones with 2 GB RAM and a 192 MB heap limit;
- avoids the bloated, text-heavy interfaces typical of AI apps.

## 2. Target users

1. **Custom-ROM users** (GrapheneOS, CalyxOS, LineageOS, /e/OS, Yaoyoro Project) who avoid GMS.
2. **Privacy-conscious power users** who bring their own API keys and want local history and no telemetry.
3. **Low-end phone owners** (1.8–4 GB RAM) where mainstream AI apps are sluggish or unavailable.
4. **Desktop + local-model users** who want their phone to ask their own PC to run commands and return results.

## 3. Principles

- **Minimal interface:** terse labels, no dates or marketing copy in the app, no text walls. Model details live in documentation.
- **Local-first, zero-account, no telemetry, no ads.**
- **Provider-native** where it matters; preserve reasoning, citations and tool calls.
- **Catalog-driven:** models, aliases, prices and deprecations come from a dated snapshot moving to a signed remote catalog.
- **Custom-ROM native:** no GMS/Firebase/FCM/Play Integrity, minimal permissions, F-Droid and reproducible builds first-class.
- **Conservative remote execution:** paired via QR, pinned HTTPS, per-command approval, off by default.
- **One excellent chat experience before breadth.**

## 4. v0.2 functional scope

| Area | Requirement | Status |
|---|---|---|
| Chat | Streaming text, stop, new chat, history, model picker, setup banner | Implemented |
| Models | Terse picker with OpenAI, Anthropic, Gemini, DeepSeek, local, demo | Implemented |
| Providers | OpenAI Responses, Anthropic Messages, Gemini, DeepSeek, OpenAI-compatible local, offline demo | Implemented; protocol-tested, live-key verification pending |
| Reasoning & code | Collapsible thinking, fenced code with Copy, lightweight streaming render then rich settle | Implemented |
| Secrets | Keystore AES-256-GCM for API keys, tokens, desktop pairing; no plaintext fallback; backups excluded | Implemented |
| History | Saved chats, open/delete; last 40 kept | Implemented (app-private JSON) |
| Theme | Light/dark system theme, fixed palette, no dynamic color | Implemented |
| **Desktop pairing** | In-app QR scanner (CameraX + ZXing, no Play Services), deep link, paste link fallback | Implemented and tested on Redmi 9AT |
| **Desktop agent** | Zero-Python-dependency HTTPS agent on PC, terminal/SVG QR, LAN + Tailscale URLs, hashed device tokens | Implemented and tested on CachyOS desktop |
| **Desktop commands** | Off by default; model requests via `desktop-exec` block; Run/Cancel card; tool result sent back; follow-up turn | Implemented and tested end-to-end over LAN |
| **Demo tool test** | Offline Demo stream emits a safe `uname -sm` command when Shell commands is on | Implemented |
| **Markdown rendering** | Headings, emphasis, inline code, links/autolinks, lists, tasks, quotes, GitHub callouts, dividers, GFM tables with alignment + horizontal scroll, highlighted fenced code | Implemented and verified on-device |
| **Web search** | Toggle in Settings (default on); provider-native search on OpenAI, Anthropic, Gemini and DeepSeek V4.1 Flash; live searching state, query summary, top-4 numbered source rows with expand, persisted with the reply; Demo simulation for offline testing | Implemented; DeepSeek live search with 13 sources verified on-device |
| **Live date/time in system prompt** | Every request starts with local date, hour-precise time (`13:00`, `14:00`, …), time-of-day period, timezone and UTC offset; relative-date guidance; truncated to the hour for prompt-cache stability; rebuilt per generation | Implemented and unit-tested |
| **Tool reliability** | Strict desktop tool prompt; tolerant tag parsing (`desktop-exec`, `desktop_exec`, `desktop-exec-command`), leading `$ ` stripping, Retry/Dismiss for failed commands | Implemented |
| **Visual polish** | Graded brand mark, provider badges, gradient bubbles/send button, layered surfaces, soft empty-state glow, richer cards; no blur or extra dependencies | Implemented |
| **Attachments** | Paperclip + share-sheet intake; images (downscale/EXIF strip), PDF (preview + native blocks), text/code, `.docx`/`.xlsx`/`.pptx` local extraction; app-private LRU storage and context caps | Implemented; unit-tested, on-device verification pending |
| **GitHub integration** | Encrypted token connect; repo list/filter, README, issues, pull requests, comments, PR diffs; attach repo/issue/PR as chat context | Implemented; JSON/unit-tested |
| **Model tools** | Provider-native function calling across OpenAI, Anthropic, Gemini, DeepSeek-compatible and Demo; read-only GitHub tools + safe `fetch_url` + approval-gated native `desktop_exec`; Settings toggle; persisted tool cards; history sanitization and hard tool-loop budget | Implemented and live-verified with DeepSeek |
| **Reasoning effort dial** | Per-model picker with Default plus documented provider-native levels: OpenAI `reasoning.effort`, Anthropic `output_config.effort`, Gemini `thinkingConfig.thinkingLevel`, DeepSeek `reasoning_effort`; persisted per model | Implemented; DeepSeek None/High verified live |
| **GitHub write actions** | Comments, issues, branches, commits, PR creation with review cards | Planned next |
| OpenAI plan auth | “Continue with ChatGPT” OSS flow | Planned |
| Attachments | Images/PDFs | Implemented in v0.2 feature pass |
| On-device engine | llama.cpp / Gemma 4 E2B/E4B | Planned in an optional arm64 flavor |

## 5. Non-functional requirements

- **Memory:** release PSS ≤ 64 MB on the 2 GB Redmi 9AT after a demo conversation. Measured 35–50 MB.
- **APK size:** release APK ≤ 5 MB. Measured 2.50 MB after adding CameraX/ZXing and the Markdown engine (no new dependencies).
- **Startup:** cold start ≤ 2 s on Redmi 9AT; hot launch < 200 ms. Measured 1.50–1.55 s cold (steady), ~0.1 s hot.
- **Scrolling:** ≤ 10% janky frames on long lists. Measured 4.2% long-chat, 3.2% settings during the v0.1 performance pass.
- **Streaming:** UI deltas throttled to ~20 fps; only the streaming leaf recomposes.
- **Privacy:** zero network calls unless the user sends a non-demo message; demo + desktop test only contacts the paired PC. No analytics or ads.
- **Permissions:** `INTERNET`; optional `CAMERA` for QR scanning only.
- **Compatibility:** minSdk 26, compile/target latest stable (37.1/37 at build time).

## 6. Desktop bridge requirements

- QR encodes desktop name, one or more HTTPS URLs (LAN, then Tailscale), a single-use pairing token and the certificate SHA-256 fingerprint.
- Pairing token is 256-bit, single-use and expires (default 10 minutes).
- Phone pins the exact leaf certificate from the QR; hostname verification is unnecessary because identity is the pinned key. Pairing keeps working if the LAN/Tailscale IP changes.
- Device tokens are 256-bit; desktop stores only SHA-256 hashes in a mode-600 file.
- **Shell commands are off by default.** When enabled, the model may request one command per reply in a `desktop-exec` code block. A card shows Cancel/Run; nothing executes without Run.
- Command execution runs as the invoking user (not root) in the configured workdir, via `/bin/bash -lc`, with request/command/timeout/output caps and process-group kill on timeout.
- Desktop logs only device ID, exit code, duration and timeout flag; no command text or output.
- Agent must not be exposed to the public internet; firewall rules are limited to LAN/Tailscale.

Details: [DESKTOP_BRIDGE.md](DESKTOP_BRIDGE.md).

## 7. Provider authentication decisions

| Provider | Current | Next |
|---|---|---|
| OpenAI | API key via Responses API | Add Sign in with ChatGPT OAuth for open-source apps (preview) behind a flag; keep API-key mode |
| Anthropic | Claude Platform API key | API keys only; do not implement Claude.ai subscription OAuth |
| Google | AI Studio Gemini API key | Free-tier indicator/cost estimator; optional Live API later |
| DeepSeek | API key, `deepseek-flash` default | Off-peak cost awareness |
| Local | Base URL + optional bearer token | mDNS discovery and `/v1/models` listing |

## 8. Deliberately not in v0.2

- Auto-running desktop commands, background agents, or commands without an approval card.
- File transfer, screenshots or full remote-desktop streaming (future).
- On-device inference, realtime voice, image/video generation, cloud accounts/sync, plugin store, automatic model routing.
- Encrypted chat database and encrypted export/import (planned).

## 9. Success criteria for v0.2

- Builds with the documented toolchain; 95 Android unit tests + 4 desktop tests pass; lint clean.
- Release APK stays ≤ 5 MB and PSS stays ≤ 64 MB on the 2 GB Redmi 9AT.
- Real LAN pairing + command approval + execution + follow-up turn verified on the target phone against the CachyOS desktop.
- No leftover pairing secrets or test chats on the phone after verification.
- GPL-3.0-only license applied consistently.

## 10. Roadmap

- **Next:** native provider tool-calling APIs, desktop file transfer/screenshots, OpenAI SIWC OAuth, encrypted chat DB, baseline profiles/Macrobenchmark CI.
- **v0.3:** on-device llama.cpp engine (Gemma 4 E2B/E4B, Qwen3.5 2B/4B) in an optional arm64 flavor, LAN mDNS discovery, MCP client with approvals, search, rich media, optional realtime voice.
- **v1.0:** security review, signed reproducible releases, F-Droid metadata.
