# Contributing to Manyfold

Thanks for helping build a lean, private, custom-ROM-friendly AI chat client.

## Development setup

- JDK 17 or newer (JDK 21 tested)
- Android SDK Platform 37.1, Build-Tools 36.0.0, Platform-Tools
- Python 3.10+ for the desktop agent (standard library only)
- `ANDROID_HOME` or a git-ignored `local.properties` with `sdk.dir=...`

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
(cd desktop && python3 -m unittest -q test_manyfold_desktop.py)
```

The wrapper downloads Gradle 9.9.4. No Android Studio is required.

## Ground rules

- **Keep the UI minimal.** No release dates, pricing essays, marketing blurbs or multi-paragraph descriptions in the app. Terse labels and one-line hints only; details belong in `docs/`.
- **Keep the base app light.** Explain any new dependency in the PR and its impact on APK size, startup and memory. Avoid DI frameworks, navigation libraries, image loaders, analytics, ads, Firebase, Play Services and WebViews. CameraX/ZXing are allowed only for the on-demand QR scanner.
- **Performance is a feature.** Do not add main-thread disk/Keystore/network work. Token deltas stay in `StreamingTextState` and never flow through `ChatUiState`.
- **Desktop commands require explicit approval.** Never add an auto-run path, background execution, or a bypass of the Run tap. Keep the desktop bridge pinned-HTTPS, single-use pairing tokens and hashed device tokens. Never log commands, tokens or command output.
- **No GMS/custom-ROM regressions.** Add permissions only with a concrete need (currently `INTERNET` and optional `CAMERA`). Local cleartext stays restricted by `LocalEndpoint.validate`.
- **Provider changes need tests.** Add or update fixture-based tests for request bodies, SSE frames, errors, system prompts/tool messages and deprecation aliases. Never commit real API keys, pairing links or recorded private conversations.
- **No unofficial auth.** Use official API-key endpoints and the documented open-source OpenAI SIWC flow when it lands. Do not add Claude.ai/ChatGPT web endpoints or subscription-cookie extraction.
- **Model catalog changes** must update `ModelCatalog.AS_OF`, the terse `meta` strings, unit tests and `docs/MODEL_CATALOG.md`, with official sources.
- **Formatting:** Kotlin official code style; Python follows PEP 8-ish stdlib style. Comments explain *why*.

## Pull requests

1. Describe the user-visible change and the device(s) tested.
2. Include before/after measurements for UI/performance changes (`am start -W`, `dumpsys meminfo`, `dumpsys gfxinfo`).
3. Ensure unit tests, lint, release build and desktop-agent tests pass.
4. By contributing you agree your contributions are licensed under **GPL-3.0-only**.

## Commit messages

Use short imperative subjects, for example:

- `feat: add QR-paired desktop bridge with approved shell tool`
- `perf: isolate streaming state from conversation state`
- `docs: add desktop bridge setup and security notes`
- `fix: map retired gemini-4-argon to carbon`
