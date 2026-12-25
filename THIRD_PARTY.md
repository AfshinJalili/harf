# What Harf is built on

| What | Where | Licence |
| --- | --- | --- |
| [tinyasr](https://github.com/dkaraush/tinyasr), the local recognizer and its models | `vendor/tinyasr`; the models are downloaded | GPL-3.0-or-later |
| [tinylid](https://github.com/dkaraush/tinylid), on-device spoken language identification (Android mobile) | `vendor/tinylid`; `tinylid.bin` is downloaded | GPL-3.0-or-later |
| [Silero VAD](https://github.com/snakers4/silero-vad), the voice detector | downloaded with the models | MIT |
| [transcribe.cpp](https://github.com/handy-computer/transcribe.cpp) and [ggml](https://github.com/ggml-org/ggml), which run the accurate models | Cargo | MIT |
| [Cohere Transcribe 2](https://huggingface.co/CohereLabs/cohere-transcribe-2.0), the accurate English model | downloaded if you want it | Apache-2.0 |
| [cohere-transcribe-2.0-persian](https://huggingface.co/paksaz/cohere-transcribe-2.0-persian) by paksaz, the accurate Persian model | downloaded if you want it | CC BY-NC 4.0: **not for commercial use** |
| [Rune](https://github.com/anomalyco/rune), the interface | Cargo | MIT |
| [Inter](https://rsms.me/inter/), the Latin typeface | in Rune | OFL-1.1 |
| [Vazirmatn](https://github.com/rastikerdar/vazirmatn), the Persian typeface | `crates/harf/assets` | OFL-1.1 |
| [Lucide](https://lucide.dev), the icons | `crates/harf/src/ui/icons.rs` | ISC |

tinyasr's models were trained mainly on [YODAS](https://huggingface.co/datasets/espnet/yodas3) (CC BY 3.0).
The other Rust crates are in `Cargo.lock`; `cargo tree` lists them.

The pill and hold-to-talk owe something to [Hex](https://github.com/anomalyco/hex) and to Telegram's
own dictation.
