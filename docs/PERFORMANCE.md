# Performance budget and measurements

## Target device

| Property | Value |
|---|---|
| Device | Redmi 9AT (`M2006C3LVG`, codename `dandelion`) |
| SoC | MediaTek MT6762G (Helio G25 class), 8× Arm Cortex-A53 up to 2.0 GHz, PowerVR GE8320 |
| RAM | 1,842,380 kB total (~1.84 GB), `ro.lmk.force_low_ram=true` |
| Display | 720×1600, 280 dpi, 60 Hz |
| OS | Yaoyoro Project 14.1 (`ro.yaoyoro.version=14.1-260724-0640-blossom`), Android 14 / API 34, security patch 2026-07-01 |
| Heap limits | `dalvik.vm.heapgrowthlimit=192m`, `dalvik.vm.heapsize=384m` |
| Storage free | ~17 GB |

Android Studio / emulator were not used; all numbers are from the physical device over ADB.

## Budgets and current measurements (v0.2.0 + attachments + GitHub + model tools, R8 release)

| Metric | Budget | Measured |
|---|---|---|
| Release APK download size | ≤ 5 MB | **2.58 MB** unsigned (2,578,181 bytes); **2.61 MB** locally signed test APK |
| Cold start (`am start -W` TotalTime) | ≤ 2.0 s | **1.64–1.70 s** steady on this feature build (1,640–1,699 ms); earlier passes 1.50–1.60 s |
| Hot launch | ≤ 200 ms | **~0.10 s** (100–103 ms) |
| Total PSS after launch | ≤ 64 MB | **~52–57 MB** on this feature build (56.8 MB with restored chats and graphics buffers); earlier clean start 34.5–50.9 MB |
| Total PSS after one chat | ≤ 64 MB | **48–50 MB** (50.0 MB after demo chat; 48.4 MB with rendered DeepSeek Markdown/search) |
| RSS after launch / after demo chat | informational | **118–131 MB / 142.5 MB** (includes shared pages + graphics reservations) |
| Java Heap attribution | < 50% of 192 MB growth limit | ~3.7–5.1 MB in `dumpsys meminfo` |
| Long-chat scrolling† | ≤ 10% janky | **4.2%** (3 of 71 frames), 11 ms median, 90th 14 ms, 95th 17 ms, 99th 25 ms |
| Settings scrolling† | ≤ 10% janky | **3.2%** (4 of 124 frames), 12 ms median, 90th 17 ms, 95th 26 ms |
| Streaming frames, mid-stream† | tracked, not gated | **18 ms** median, 23.5% janky (4 of 17 frames) on this Helio G25-class CPU |
| Streaming update rate | 15–20 UI updates/s | **50 ms throttle** (~20 updates/s) |
| Touch targets | ≥ 44 dp | 46–48 dp for primary actions |

† Scroll and frame-distribution numbers were captured on the target device during the v0.1 performance pass with the same reverse-list and leaf-streaming architecture. The v0.2 changes were UI simplification, CameraX/ZXing (only loaded by the QR screen) and desktop command cards; cold start, PSS and APK size were re-measured for v0.2. A clean v0.2 scroll re-run is still desirable in the baseline-profile/Macrobenchmark milestone.

`dumpsys meminfo` PSS includes graphics buffers and code. RSS counts shared pages, so it is normal for RSS to exceed PSS by a large factor.

## What makes it small and fast

1. **Minimal dependency stack.** No Hilt, Room, Navigation Compose, kotlinx.serialization, WorkManager, Coil, WebView, analytics, ads, or Play Services. Runtime dependencies: Compose UI/Foundation/Material3, Activity Compose, Lifecycle Compose/ViewModel, Coroutines, OkHttp, core icons, CameraX 1.7.0 and ZXing core 3.5.4. `org.json` comes from Android.
2. **On-demand camera stack.** CameraX and ZXing add ~1 MB to the APK, but camera classes/providers are only touched when `QrScannerScreen` opens. Chat cold start and the home screen do not initialize them; the camera analyzer is single-threaded, keep-only-latest, throttled to 120 ms, and shut down on dispose.
3. **R8 full minification + resource shrinking.** Release build only includes referenced Material icons, vector-only branding, no custom fonts, and English-only resources for now.
4. **Streaming state isolation.** `StreamingTextState` (`@Stable` with two `mutableStateOf` strings) is read only by `StreamingBody`. High-frequency deltas never touch `ChatUiState`, copy the conversation list, recompose the top bar/composer, or diff `LazyColumn` items.
5. **Throttled deltas.** The ViewModel flushes snapshot state at most every 50 ms; incoming deltas still append immediately to `StringBuilder`s.
6. **Cheap streaming render, rich settle.** Streaming shows one plain `Text` (no Markdown parsing, no `SelectionContainer`, no code-block or table subcomposition). The settled message is converted once to parsed Markdown blocks (headings, lists, tables, callouts, highlighted code) + command cards.
7. **Reverse `LazyColumn`.** Newest message is index 0 at the bottom; growing text stays anchored without per-token `scrollToItem`. Scroll-to-bottom runs only on conversation change or message-count change while near the end.
8. **Lazy I/O.** Conversations load on IO; Keystore readiness uses non-decrypting `contains()`; OkHttp and provider instances initialize on first send; provider secrets and desktop pairing decrypt on IO.
9. **No dynamic color, blur, gradients or wallpaper extraction.** Fixed light/dark palettes.
10. **Terse UI.** The minimal UI removes dozens of text nodes from the picker/settings; the model picker now composes 2-line rows, and the home screen has three short suggestion rows instead of four verbose ones.
11. **Markdown only at settle.** Block parsing, inline `AnnotatedString` building, table sizing and code tokenization run once when a stream finishes, not on each 50 ms delta. Parsed blocks live in `remember(message.content)`; table cell strings and highlighted code are remembered. Streaming still renders one plain `Text`. The Markdown engine is pure Kotlin with no new dependencies.
12. **Static visual richness.** Gradients (brand mark, user bubble, send button, empty-state glow) are drawn by Compose without blur, large bitmaps or animations; provider/GitHub/web/terminal badges are vector/Canvas tiles. Source cards collapse to the top 4 with a Show all toggle; GitHub lists cap fetched items (50 repos, 30 issues/PRs, 12 shown per section).
13. **Attachments stay bounded.** Image decode uses `inSampleSize`, re-encodes to JPEG (metadata stripped), and caps at 1568 px / 4 MB. Requests keep full attachments only on the two newest user turns (≤12 MB); older turns become text markers. Office/text extraction is capped at 60k chars. PDF previews are small JPEGs rendered once.
14. **Tool loop is bounded.** At most 4 automatic tool rounds plus one final no-tool answer; tool results are truncated (GitHub text 60k/logs 24k, web pages 14k), and network/disk work runs on IO. New UI uses static Canvas glyphs/badges and no new dependencies; APK remains ~2.6 MB.

## Measurement commands

```bash
# Cold start
adb shell am force-stop io.github.peter5235252.manyfold
adb shell am start -W -n io.github.peter5235252.manyfold/.MainActivity

# Memory
adb shell dumpsys meminfo io.github.peter5235252.manyfold

# Frame stats for an interaction window
adb shell dumpsys gfxinfo io.github.peter5235252.manyfold reset
# ... perform interaction ...
adb shell dumpsys gfxinfo io.github.peter5235252.manyfold | \
  grep -E 'Total frames|Janky frames|percentile|Slow UI|Missed Vsync'

# Hot launch
adb shell input keyevent KEYCODE_HOME
adb shell am start -W -n io.github.peter5235252.manyfold/.MainActivity
```

Cold starts used 1 s sleeps between force-stop and start, screen awake, dark mode, Wi-Fi on. ADB `input` runs an instrumentation process on-device, so touch latency is not finger input latency.

## Measurements

v0.2.0 + attachments + GitHub + provider-native tools (final build) on Redmi 9AT:

| Test | Result |
|---|---:|
| APK unsigned (`app-release-unsigned.apk`) | 2,578,181 bytes (2.58 MB) |
| APK test-signed | 2,614,924 bytes |
| Cold start steady-state (3 runs) | 1,691 / 1,699 / 1,640 ms |
| Cold start after install | 1,605–1,674 ms |
| Hot launch | ~100 ms |
| PSS at home with restored chats | 56.8 MB (56,849 KB) |
| PSS with rendered DeepSeek web-search reply | 48.4 MB (measured on the previous polish build) |
| Android unit tests | 95 passing |

Live on-device verification for this build: GitHub token connect/repo browse/repo context attach; DeepSeek provider-native `github_read_file` and `fetch_url` tool calls + results; text, `.docx`, image and PDF attachment understanding; non-condescending style checks. Test chats/attachments/GitHub token were removed and the original chat history restored afterward.

Earlier Markdown-only pass: APK 2.50 MB unsigned / 2.53 MB signed; cold start 1,533–1,550 ms; PSS 48.4 MB with rendered Markdown chat.

v0.1 performance pass (same 2 GB device; list/streaming design unchanged):

| Test | Frames | Janky | 50th | 90th | 95th | 99th |
|---|---:|---:|---:|---:|---:|---:|
| Settings list scroll | 124 | 4 (3.2%) | 12 ms | 17 ms | 26 ms | 69 ms |
| Long chat scroll | 71 | 3 (4.2%) | 11 ms | 14 ms | 17 ms | 25 ms |
| Demo stream, mid-stream | 17 | 4 (23.5%) | 18 ms | 81 ms | 89 ms | 89 ms |
| Demo stream before state isolation | 39 | 34 (87.2%) | 29 ms | 89 ms | 150 ms | 200 ms |

> The Helio G25 is a 2019-era low-end CPU; a 16.7 ms frame budget is tight for Compose text layout and lazy-list remeasure even for one `Text`. The streaming path is optimized for perceived liveness and successful input, not 60 fps text updates. Chat scrolling, settings, and navigation meet the 60 fps target.

## Known gaps / next performance work

- **Baseline profiles + Macrobenchmark:** generate profiles for startup, chat scroll, model sheet and desktop pairing; add instrumentation benchmark runs to CI/physical devices.
- **Chunked streaming text:** if devices still jank while streaming, freeze settled paragraph chunks into separate immutable `Text` nodes so only the live tail is re-laid out.
- **Memory after CameraX use:** the QR scanner memory was not separately profiled after closing; verify camera provider teardown and PSS returns to baseline on low-RAM devices.
- **Long histories:** JSON persistence copies the whole conversation list at settle; replace with encrypted SQLite before branching/thousands of messages and measure DB open time.
- **On-device engine:** keep native libraries out of the base flavor; never load model files into the Java heap; isolate generation from the UI thread.
- **Compose migrations:** a few APIs emit deprecation warnings (`BasicTextField` string overload, `LocalClipboardManager`, `rememberModalBottomSheetState`); migrate after behavior is covered by UI tests.
