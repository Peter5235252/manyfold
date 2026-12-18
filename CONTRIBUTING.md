# Contributing to Manyfold

Thanks for helping build a lean, private, custom-ROM-friendly AI chat client.

## Development setup

- JDK 17 or newer (JDK 21 tested)
- Android SDK Platform 37.1, Build-Tools 36.0.0, Platform-Tools
- `ANDROID_HOME` or a git-ignored `local.properties` with `sdk.dir=...`

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The wrapper downloads Gradle 9.9.4. No Android Studio is required.

## Ground rules

- **Keep the base app light.** Explain any new dependency in the PR and its impact on APK size, method count, startup, and memory. Avoid DI frameworks, navigation libraries, image loaders, analytics, ads, Firebase, Play Services, and WebViews in the base app.
- **Performance is a feature.** Do not add main-thread disk/Keystore/network work. Streaming updates must stay isolated to `StreamingTextState`; do not route token deltas through `ChatUiState`.
- **No GMS/custom-ROM regressions.** Do not add permissions without a concrete user-facing need. Cleartext stays restricted by `LocalEndpoint.validate`.
- **Provider changes need tests.** Add or update fixture-based tests for request bodies, SSE frames, errors, and deprecation aliases. Never commit real API keys or recorded private conversations.
- **No unofficial auth.** Use official API-key endpoints and the documented open-source OpenAI SIWC flow when it lands. Do not add Claude.ai/ChatGPT web endpoints or subscription-cookie extraction.
- **Model catalog changes** must update `ModelCatalog.AS_OF`, the relevant unit test expectation, and `docs/MODEL_CATALOG.md`, with official sources.
- **Formatting:** Kotlin code style is official (`kotlin.code.style=official`). Keep functions small and comments focused on *why*.

## Pull requests

1. Describe the user-visible change and the device(s) tested.
2. Include before/after measurements for UI/performance changes when relevant (`am start -W`, `dumpsys meminfo`, `dumpsys gfxinfo`).
3. Ensure `testDebugUnitTest`, `lintDebug`, and `assembleRelease` pass.
4. By contributing you agree your contributions are licensed under Apache-2.0.

## Commit messages

Use short imperative subjects, for example:

- `feat: add OpenAI Responses provider adapter`
- `perf: isolate streaming state from conversation state`
- `docs: add provider authentication notes`
- `fix: map retired gemini-4-argon to carbon`
