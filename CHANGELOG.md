# Changelog

## 0.2.0 (2026-12-23)

Beta release focused on transcription accuracy, both offline and with Gemini.

- **Accurate local models (optional):** download Cohere Transcribe 2 models for Persian and English (1.66 GB each, run with Vulkan GPU acceleration when available, or CPU) from **Speech → Accurate models**. Roughly cuts offline word error rate in half: English drops from 9.6% to **4.5%** (beating Whisper large-v3-turbo), mixed speech from 9.5% to **5.7%**, and Persian from 8.4% to **6.1%**. The lightweight tinyasr models continue to show live text while you talk.
- **Better Gemini accuracy:** defaults to `gemini-transcribe-live-1`, combines Gemini with the local recognizer via word-level voting (recovering dropped clauses and language switches), and tightens the cleanup prompt so it fixes slips without rewriting phrasing, half-spaces, or small numbers. Mixed speech drops from 6.4% to **4.9%**, English to **4.2%**, and Persian to **5.8%** (5.7% without cleanup).
- **Persian & text cleanup fixes:** better half-space handling for compound words and verb prefixes (`می‌`), restart/self-correction deduplication across half-space differences, preserved ordinal suffixes (`ـمی`) and spoken units, and no duplicate words across long chunk boundaries.
- **Release numbering:** Harf is in beta; switched to `0.x` versioning (renumbering the initial 2026-12-22 release to `0.1.0`).

## 0.1.0 (2026-12-22)

The first beta release (originally tagged `v1.0.0`).

- Hold a key, talk, let go: the text lands where the cursor is, in any app.
- Two engines. **On this computer**: Telegram's tinyasr, 73 languages, about 35 MB a download, no internet. **Gemini**: live transcription with your own API key, and a cleanup pass for slips and names. If Gemini can't be reached, the local engine takes over.
- Persian and English in one sentence, on both engines.
- A pill that shows the words while you talk, and a tray panel with your last dictations.
- A window with history, your own words, and settings for speech, text, the shortcut and each app. In English and Persian, light and dark.
- Spoken punctuation, half-spaces, Persian or Latin digits, filler words taken out.
- A command line for all of it, `harf doctor` included.
- Packages for Arch, Debian and Ubuntu, Fedora and openSUSE, an AppImage and an installer script.
