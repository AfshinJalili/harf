# Harf for Android (حرف موبایل)

Voice typing for Android in every app. Speak Persian, English, or both in one sentence — Harf writes what you say right where your cursor is.

**[Download harf-android.apk](https://github.com/AfshinJalili/harf/releases/latest/download/harf-android.apk)**, Android 8 or newer. [How to set it up](../README.md#android).

Built with Kotlin, Jetpack Compose, Material 3, and a native Rust/JNI bridge over [`tinyasr`](../vendor/tinyasr) + [`tinylid`](../vendor/tinylid).

## Highlights

- **100% Harf brand & Firuzeh design system:** single source of truth in [`design/tokens/build/build_tokens.py`](design/tokens/build/build_tokens.py) (`#12161B` Ink, `#F6F3EC` Paper, `#2BC8B7` Firuzeh, `#0B7469` Firuzeh Deep) with WCAG AA contrast checks, variable **Vazirmatn** typography (`../crates/harf/assets/Vazirmatn.ttf`), and Harf's 5-bar H-voice adaptive launcher & notification icons ([`design/brand/build/android_icons.py`](design/brand/build/android_icons.py)).
- **Mobile-optimized on-device models (`tinyasr` INT4, ~30–38 MB each):**
  - `en-fa` — Persian & English bilingual with automatic `tinylid` language detection *(recommended default)*
  - `fa` — Dedicated Persian model for higher Persian-only accuracy
  - `en-es-it-pt`, `ar`, `tr-az`, `fr-de` — Additional lightweight packs from Harf's verified catalog
  - Every download is pinned by SHA-256 and falls back automatically to the Hugging Face mirror on network or HTTP errors.
- **Online Gemini engine (`gemini-transcribe-live-1` + hedged `gemini-3.5-flash-lite` Cleanup):**
  - Live WebSocket streaming with `customVocabulary` from your Word list
  - Quota-free API key verification (`/v1beta/models?pageSize=1`) and Android Keystore AES-256-GCM encryption
  - Automatic fallback to your installed on-device model when offline, or on mid-session network/quota errors
- **Persian & English writing polish (`HarfTidy`):**
  - Persian half-spaces (`می‌خوام`, `کتاب‌ها`), hamza fixes (`رئیس`, `مسائل`), hesitation/filler removal, spoken punctuation (`خط جدید`, `new line`), script-matched punctuation (`، ؛ ؟`), and configurable digit style (Auto / Persian / Latin).
  - Native `tinyasr_session_set_context` beam biasing for custom Word list entries.
- **Two insertion modes:**
  - Floating Bubble + Card via `HarfAccessibilityService` (with per-app drag position memory, Undo insertion, auto-insert on pause, excluded apps, and strict password/PIN refusal)
  - `HarfVoiceImeService` Voice keyboard IME (works without accessibility permissions)

## Build & test

Requires JDK 17 (plus JDK 21 for Robolectric tests), Android SDK (compileSdk 37, NDK, CMake 3.22.1), and Rust with Android targets (`aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android`).

```sh
cd mobile
./gradlew -p buildSrc test                                # Design token & linter tests
./gradlew checkDesignSystem                               # No raw Color/dp/sp/Shape outside HarfTheme
./gradlew testDebugUnitTest                               # Unit + Roborazzi preview tests
./gradlew verifyRoborazziDebug                            # Compare all @Preview screens against baselines
./gradlew lintDebug assembleDebug                         # Build Rust + JNI + debug APK
```

Debug APK output: `mobile/app/build/outputs/apk/debug/app-debug.apk` (package ID `com.afshinjalili.harf.debug`).
