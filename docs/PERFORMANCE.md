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

## Budgets

| Metric | Budget | Measured v0.1.0 (R8 release) |
|---|---|---|
| Release APK download size | ≤ 5 MB | **1.47 MB** (2.78 MB uncompressed) |
| Cold start (`am start -W` TotalTime) | ≤ 2.0 s | **1.37–1.64 s** (steady ~1.4 s; first launch after `pm clear`: 1.49–1.64 s) |
| Hot launch | ≤ 200 ms | **~100 ms** |
| Total PSS after launch | ≤ 64 MB | **~45–46 MB** |
| Total PSS after demo chat | ≤ 64 MB | **~50–51 MB** |
| Heap growth limit headroom | < 50% used | Java Heap ~3.6 MB idle, ~5.4 MB after chat (PSS attribution; `dumpsys meminfo` Java Heap column) |
| Long-chat scrolling jank | ≤ 10% | **4.2%** (3 of 71 frames) |
| Scrolling median frame | ≤ 16 ms | **11 ms** (90th 14 ms, 95th 17 ms, 99th 25 ms) |
| Settings scroll jank | ≤ 10% | **3.2%** (4 of 124 frames), median 12 ms |
| Streaming jank (mid-stream) | tracked, not gated | **23.5%** (4 of 17 frames), median 18 ms |
| Streaming update rate | 15–20 UI updates/s | **50 ms throttle** (~20 updates/s) |
| Touch targets | ≥ 44 dp | 46–48 dp for primary actions |

`dumpsys meminfo` PSS is total process memory including graphics buffers and code; it is not the Java heap limit. RSS was 127–143 MB, normal because it counts shared pages and reserved graphics memory.

## What makes it small and fast

1. **No heavy architecture stack.** No Hilt, Room, Navigation Compose, kotlinx.serialization, WorkManager, Coil, WebView, analytics, ads, or Play Services. Only Compose UI/Foundation/Material3, Activity Compose, Lifecycle Compose/ViewModel, Coroutines, OkHttp, and core icons. `org.json` comes from the Android platform.
2. **R8 full minification + resource shrinking** in release; English-only resources for now; only five Material icons referenced so unused icons are stripped; vector-only branding (no PNGs or custom fonts).
3. **Streaming state isolation.** `StreamingTextState` (`@Stable` class with two `mutableStateOf` strings) is read only by `StreamingBody`. High-frequency token updates do not mutate `ChatUiState`, copy the conversation list, recompose the top bar or composer, or invoke `LazyColumn` item diffing. `AssistantMessage` labels and the user bubble are skipped.
4. **Throttled deltas.** The ViewModel flushes streaming snapshot state at most once per 50 ms. Token arrival can be much faster; the network collector still appends immediately to `StringBuilder`s.
5. **Cheap streaming render, rich settle.** While streaming, the reply is one plain `Text` (no Markdown parsing, no `SelectionContainer`, no code-block subcomposition). When the stream ends, the settled message is converted once to reasoning block + fenced code blocks + selection container.
6. **Reverse `LazyColumn`.** The newest message is index 0 at the bottom. Growing text remains anchored without per-token `scrollToItem` calls. Scrolling runs only when a conversation opens or a message is added while the user is near the bottom.
7. **No startup work on the main thread for storage.** Conversations load on `Dispatchers.IO`; Keystore readiness uses non-decrypting `contains()` checks; OkHttp and provider instances are lazily initialized only on first send; provider secret decryption happens on IO when sending.
8. **No dynamic color.** Wallpaper color extraction at startup is skipped; fixed light/dark palettes are used instead. No blur, gradients, large elevation shadows, or background animations.
9. **R8-friendly code.** One module, no reflection-heavy serialization; provider JSON uses platform `org.json`.

## Measurement commands

```bash
# Cold start (force-stop first)
adb shell am force-stop io.github.peter5235252.manyfold
adb shell am start -W -n io.github.peter5235252.manyfold/.MainActivity

# Memory
adb shell dumpsys meminfo io.github.peter5235252.manyfold

# Frame stats for an interaction window
adb shell dumpsys gfxinfo io.github.peter5235252.manyfold reset
# ... perform the interaction ...
adb shell dumpsys gfxinfo io.github.peter5235252.manyfold | \
  grep -E 'Total frames|Janky frames|percentile|Slow UI|Missed Vsync'

# Hot launch
adb shell input keyevent KEYCODE_HOME
adb shell am start -W -n io.github.peter5235252.manyfold/.MainActivity
```

Cold starts were measured with 1 s sleeps between force-stop and start, screen awake, dark mode, Wi-Fi on. Settings/chat scroll tests used 200–300 ms `input swipe` gestures. ADB's `input` command itself runs an instrumentation process on-device, so touch latency is not representative of finger input.

## Measured results (release build, R8)

| Test | Frames | Janky | 50th | 90th | 95th | 99th |
|---|---:|---:|---:|---:|---:|---:|
| Settings list scroll | 124 | 4 (3.2%) | 12 ms | 17 ms | 26 ms | 69 ms |
| Long chat scroll (71 frames, earlier build) | 71 | 3 (4.2%) | 11 ms | 14 ms | 17 ms | 25 ms |
| Demo stream, mid-stream (after state isolation) | 17 | 4 (23.5%) | 18 ms | 81 ms | 89 ms | 89 ms |
| Demo stream, cumulative incl. rich settle | 27 | 9 (33.3%) | 18 ms | 81 ms | 89 ms | 97 ms |
| Demo stream, before streaming isolation (baseline) | 39 | 34 (87.2%) | 29 ms | 89 ms | 150 ms | 200 ms |

Memory observations:

| Point | Total PSS | Total RSS | Java Heap | Graphics |
|---|---:|---:|---:|---:|
| After cold start | 45.2 MB | 127.8 MB | 3.6 MB | 17.5 MB |
| After demo streaming | 50.4–51.5 MB | 139.8–143.0 MB | 5.4 MB | 14.4 MB |
| Fresh install, clean start | 46.1 MB | 131.3 MB | 3.6 MB | 21.3 MB |

> The Helio G25 is a 2019-era 28 nm-class CPU. A 16.7 ms frame budget is tight for Compose text layout and lazy-list remeasure even for one `Text`. The streaming path is therefore optimized for *perceived* liveness and successful input, not 60 fps text updates. Long-chat scrolling, settings, and navigation meet the 60 fps target.

## Known gaps / next performance work

- **Baseline profiles and Macrobenchmark:** generate a baseline profile for startup, chat scroll, and model sheet; add `androidx.benchmark.macro` instrumentation tests to CI with a rooted/emulator profile or a physical device.
- **Chunked streaming text:** if a device still janks while streaming, freeze settled paragraph chunks into separate immutable `Text` nodes so only the live tail is re-laid out.
- **Larger local history:** JSON snapshots copy the whole list at finish; fine for 40 conversations, but replace with encrypted SQLite/room before branching or thousands of messages. Measure DB open time on this device.
- **On-device engine:** any llama.cpp integration must keep native libraries out of the base flavor until measured; model files (multi-GB) must never be loaded into the Java heap, and generation must be isolated from the UI thread.
- **Compose API migrations:** a few APIs emit deprecation warnings (`BasicTextField` string overload, `LocalClipboardManager`, `rememberModalBottomSheetState`); migrate after the behavior is covered by screenshot/instrumentation tests.
- **StrictMode / perfetto traces:** not run in v0.1; add for the v0.2 storage change.
