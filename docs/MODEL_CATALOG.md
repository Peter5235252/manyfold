# Model catalog snapshot — 2026-12-18

This is the reference behind the bundled catalog in `ModelCatalog.kt`. The app picker intentionally shows only a model name and one short meta line; dates, release notes, prices context and sources live here. Prices are USD per 1M tokens (input / output unless noted) from official provider pages on 2026-12-18. Availability and pricing change often; a signed remote catalog is planned so the app does not need a release to update.

## OpenAI

| Model | API ID | Context / output | Notes | Price |
|---|---|---|---|---|
| GPT-6.3 Astra | `gpt-6.3-astra` | 1,050,000 / 128,000 | Released Dec 11, 2026. Flagship for coding, visual design, research. Text, image, audio input; text output. Reasoning effort `low`–`max`; persistent mode up to 24 h in Responses API beta. | $8 / $40; cached input $0.40; >272K input: $16 input, $60 output |
| GPT-6.2 Sol | `gpt-6.2-sol` | 1,050,000 / 128,000 | Released Nov 17, 2026. Everyday value model. Text + image input. No audio/video. | $2 / $10; cached input $0.10 |
| GPT-6.1 Terra | `gpt-6.1-terra` | 1,050,000 / 128,000 | Released Oct 26, 2026. Fast, efficient model for visual reasoning, precise computer use and clear writing. Text + image input; text output. Reasoning effort `none`–`max`; tool calling via Responses API; web search supported. Knowledge cutoff Jun 1, 2026. | $1 / $5; cached input $0.05; >272K input: $2 input, $7.50 output |
| GPT-6 Luna | `gpt-6-luna` | 1,050,000 / 128,000 | Most efficient model for focused, high-volume tasks (with GPT-6 Sol launch, Sep 2026). Text + image input; text output. Reasoning effort `none`–`max`; tool calling via Responses API; web search supported. Knowledge cutoff May 18, 2026. Chat Completions function calling only with `reasoning_effort: none`. | $0.10 / $0.50; cached input $0.01; >272K input: $0.20 input, $0.75 output |
| GPT-6.2 Astra | `gpt-6.2-astra` | 1,050,000 / 128,000 | Superseded by 6.3 Astra at the same price; not in the default picker. | $8 / $40 |
| GPT-6.3 Sol | — | — | **Not released as of 2026-12-18.** GPT-6.2 Sol remains the mid/high value tier above Terra. | — |

Sources: [GPT-6.3 Astra announcement](https://openai.com/index/introducing-gpt-6-3-astra), [GPT-6.3 Astra model page](https://developers.openai.com/api/docs/models/gpt-6.3-astra), [GPT-6.2 Sol model page](https://developers.openai.com/api/docs/models/gpt-6.2-sol), [GPT-6.2 launch](https://openai.com/index/introducing-gpt-6-2-astra-sol/), [GPT-6.1 Terra model page](https://developers.openai.com/api/docs/models/gpt-6.1-terra), [GPT-6 Luna model page](https://developers.openai.com/api/docs/models/gpt-6-luna), [GPT-6 Sol and Luna launch](https://openai.com/index/introducing-gpt-6-sol-and-luna/).

## Google Gemini

| Model | API ID | Context / output | Notes | Price (paid tier) |
|---|---|---|---|---|
| Gemini 4 Carbon | `gemini-4-carbon` | 1M / 64K default, up to 1M | Strongest reasoning. Text, image, audio, video, documents. Replaces Argon. Not on free tier. | $4 / $20; implicit cache $0.20 |
| Gemini 4 Neon | `gemini-4-neon` | 1M / 64K default, up to 1M | Released Nov 18, 2026. Frontier-level intelligence with faster end-to-end tasks. Not on free tier. | $3 / $15; implicit cache $0.15 |
| Gemini 4 Hydrogen | `gemini-4-hydrogen` | 1M / 64K default, up to 1M | Released Nov 12, 2026. Everyday speed; free tier available (free-tier data may be used to improve Google products). | $1.50 / $7.50; free tier |
| Gemini 4 Argon | `gemini-4-argon` | — | **Deprecated.** No longer selectable in AI Studio; from Dec 15, 2026 existing API calls route to `gemini-4-carbon` at Carbon rates; new projects cannot call it. The app maps the old ID to Carbon. | Retired |

Other current Gemini models (not in the v0.1 picker): Gemini Live 1 (`gemini-live-1`, Dec 16), Gemini Live Duplex 1 (`gemini-live-duplex-1`, beta), Gemini 4 Live / Live Translate (Dec 2), Gemini Transcribe 1 / Transcribe Live 1 (Dec 10), Nano Banana 3 image model (`gemini-nano-banana-3`, Dec 8), `gemini-3.8-flash` (previous-generation stable), Gemini 3.8 TTS / transcribe variants.

Sources: [Gemini models](https://ai.google.dev/gemini-api/docs/models), [Gemini pricing](https://ai.google.dev/gemini-api/docs/pricing), [Gemini deprecations](https://ai.google.dev/gemini-api/docs/deprecations).

## Anthropic Claude

| Model | API ID | Context / output | Notes | Price |
|---|---|---|---|---|
| Claude Fable 5.2 | `claude-fable-5-2` | 1M / 128K | Released Nov 9, 2026. Top model for demanding long-horizon work; adaptive thinking always on. Fast mode up to 2.5× output speed. Mythos 5.2 is the same underlying model under restricted verification programs. | $8 / $40; fast mode $16 / $80 |
| Claude Opus 5.5 | `claude-opus-5-5` | 1M / 128K | Released Sep 22, 2026. Anthropic’s recommended daily driver for agentic coding and knowledge work. | $4 / $20 |
| Claude Sonnet 5.5 | `claude-sonnet-5-5` | 1M / 128K | Released Sep 28, 2026. Speed/intelligence balance for everyday work. | $2 / $10 |
| Claude Haiku 5.5 | `claude-haiku-5-5` | 1M / 128K | Released Oct 7, 2026. High-volume, latency-sensitive work. | $0.10 / $0.50 up to 100K prompt; $0.50 / $2.50 over 100K |

No Claude Opus 5.6 / Sonnet 5.6 existed as of 2026-12-18; the 5.5 series remains current. Consumer Claude Free/Pro/Max OAuth is not used by third-party apps; use Claude Platform API keys.

Sources: [Claude Fable 5.2 and Mythos 5.2](https://www.anthropic.com/claude-fable-and-mythos-5-2), [Claude models overview](https://console.anthropic.com/docs/en/about-claude/models/overview), [Claude Haiku 5.5](https://docs.anthropic.com/en/docs/models/haiku-5-5/overview).

## DeepSeek

| Model | API ID | Context / output | Notes | Price (peak / off-peak) |
|---|---|---|---|---|
| DeepSeek V4.1 Flash (1214) | `deepseek-flash` | 1M / 384K max | Latest checkpoint released Dec 14, 2026, live on web, app and API. Thinking mode on by default plus non-thinking mode; vision, tool calls, JSON, Responses API, Anthropic-format API. Open weights: [DeepSeek-V4.1-Flash-1214](https://huggingface.co/deepseek-ai/DeepSeek-V4.1-Flash-1214) under MIT. 552B-parameter MoE backbone (8B active input / 16B active output); server-class size. | Input $0.30 / $0.15; output $1.20 / $0.60; cache hit $0.006 / $0.003 |
| DeepSeek V4 Pro (0813) | `deepseek-v4-pro` | 1M / 384K max | Previous-generation hosted model; no vision. | Input $1.32 / $0.66; output $3.96 / $1.98 |
| DeepSeek V4.1 Pro | — | — | **Not released as of 2026-12-18.** | — |

Peak hours: 01:00–04:00 and 06:00–10:00 UTC, Monday–Friday, excluding Chinese public holidays. All other hours are off-peak at 50% of peak rates.

Sources: [DeepSeek models & pricing](https://api-docs.deepseek.com/quick_start/pricing), [DeepSeek changelog](https://api-docs.deepseek.com/updates), [DeepSeek-V4.1-Flash-1214 news](https://api-docs.deepseek.com/news/news261214).

## Open-weight models relevant to Manyfold

| Model family | License | Sizes / architecture | Context | Why it matters |
|---|---|---|---|---|
| Gemma 4 (Google DeepMind) | Apache 2.0 | E2B (2.3B effective, 5.1B with embeddings), E4B (4.5B effective, 8B with embeddings), 12B Unified (11.95B dense), 26B A4B MoE (3.8B active), 31B dense | 128K for E2B/E4B; 256K for 12B/26B/31B | Best on-device family: E2B/E4B/12B accept text, image, audio; 26B/31B accept text/image. E2B/E4B target phones; 12B Unified targets high-end phones/laptops. |
| Qwen3.5 (Alibaba) | Apache 2.0 | 0.8B, 2B, 4B, 9B; also 27B, 35B-A3B, 122B-A10B, 397B-A17B | 262K native (larger variants) | Small 2B/4B sizes are good on-device candidates; 4B is realistic on a 6 GB desktop GPU. |
| Qwen3.8-27B (Alibaba) | Apache 2.0 | 27B dense, native vision-language | 262K native, extendable to 1M | Strong local workstation model; ~24 GB GPU at 4-bit. |
| Qwen4-35B-A3B (Alibaba) | Apache 2.0 | 35B total / 3B active, plus 20B n-gram embedding and 2B MTP; vision | 1,048,576 native | First open Qwen4 model (Dec 2026); supported by llama.cpp, Ollama, LiteRT-LM. Strong home-lab model; not phone-class. |
| DeepSeek V4.1 Flash 1214 | MIT | 552B MoE backbone, 8B/16B active | 1M | Server-class open weights; excellent via cheap hosted API. |
| GLM-5.3-Flash (Z.ai) | MIT | ~320B total / 18B active, multimodal | 1M | Server-class low-cost agent model. |
| gpt-oss-120b / 20b (OpenAI) | Apache 2.0 | MoE | — | Established home-server open-weight options. |

Sources: [Gemma 4 model card](https://gemma.ai/models/gemma-4/model-card/), [Qwen3.8-27B](https://huggingface.co/Qwen/Qwen3.8-27B), [Qwen4-35B-A3B](https://huggingface.co/Qwen/Qwen4-35B-A3B), [DeepSeek-V4.1-Flash-1214](https://huggingface.co/deepseek-ai/DeepSeek-V4.1-Flash-1214), [GLM-5.3-Flash](https://huggingface.co/zai-org/GLM-5.3-Flash).

### What this means for the development host

The dev host has a GTX 1660 SUPER with 6 GB VRAM and 15.6 GiB RAM:

- Comfortable: Gemma 4 E4B Q4, Qwen3.5 4B, Gemma 4 E2B.
- Tight/partial offload: Gemma 4 12B Unified Q4, Qwen3.5 9B Q4.
- Not local on this host: Qwen4-35B-A3B, Qwen3.8-27B, DeepSeek V4.1 Flash 1214, GLM-5.3-Flash. Use a hosted API or a larger LAN/Tailscale machine.

## Reasoning effort values (verified 2026-12-18)

The app’s reasoning dial shows **Default** (omit the parameter) plus only the values below. Sources: [OpenAI reasoning guide](https://developers.openai.com/api/docs/guides/reasoning), [GPT-6.3 Astra](https://developers.openai.com/api/docs/models/gpt-6.3-astra), [GPT-6.2 Sol](https://developers.openai.com/api/docs/models/gpt-6.2-sol), [GPT-6.1 Terra](https://developers.openai.com/api/docs/models/gpt-6.1-terra), [GPT-6 Luna](https://developers.openai.com/api/docs/models/gpt-6-luna), [Anthropic effort](https://platform.claude.com/docs/en/build-with-claude/effort), [Anthropic thinking](https://platform.claude.com/docs/en/build-with-claude/thinking), [Gemini thinking levels](https://ai.google.dev/gemini-api/docs/thinking), [DeepSeek Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion).

| Model | API field | Supported efforts |
|---|---|---|
| GPT-6.3 Astra | Responses `reasoning.effort` | `low`, `medium`, `high`, `xhigh`, `max` (no `none`) |
| GPT-6.2 Sol | Responses `reasoning.effort` | `low`, `medium`, `high`, `xhigh`, `max` (no `none`) |
| GPT-6.1 Terra | Responses `reasoning.effort` | `none`, `low`, `medium`, `high`, `xhigh`, `max` |
| GPT-6 Luna | Responses `reasoning.effort` | `none`, `low`, `medium`, `high`, `xhigh`, `max` |
| Claude Fable 5.2 / Opus 5.5 / Sonnet 5.5 / Haiku 5.5 | Messages `output_config.effort` | `low`, `medium`, `high`, `xhigh`, `max` |
| Gemini 4 Carbon | `generationConfig.thinkingConfig.thinkingLevel` | `low`, `medium`, `high` |
| Gemini 4 Neon | `generationConfig.thinkingConfig.thinkingLevel` | `low`, `medium`, `high`, `xhigh` |
| Gemini 4 Hydrogen | `generationConfig.thinkingConfig.thinkingLevel` | `low`, `medium`, `high`, `xhigh` |
| DeepSeek V4.1 Flash / V4 Pro | Chat Completions `reasoning_effort` | `none`, `low`, `high`, `max` (`medium`/`xhigh` map to `high`; `minimal` maps to `low`) |
| Local server / Demo | — | Not exposed (backend-dependent) |

Notes: Anthropic’s efforts control adaptive thinking depth (Fable/Opus are always thinking); Claude defaults are `high` except Opus 5.5 and Haiku 5.5 (`medium`). Gemini defaults are `medium` on Carbon and `high` on Neon/Hydrogen. OpenAI’s GPT-6.3 Astra / GPT-6.2 Sol reject `none`; GPT-6.1 Terra and GPT-6 Luna accept it. DeepSeek defaults to `high` thinking when omitted.

## Catalog maintenance rules

1. Never keep a retired ID in the default picker; add it to `deprecatedAliases` instead.
2. Record price context where it matters (long-context thresholds, off-peak windows, Haiku’s 100K tier).
3. Keep “latest” claims tied to a dated snapshot or official source; do not present rumors as releases (e.g., GPT-6.3 Sol, DeepSeek V4.1 Pro).
4. Update `AS_OF` and unit tests together with any catalog change.
