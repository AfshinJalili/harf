# What Harf is built on

| What | Where | Licence |
| --- | --- | --- |
| [tinyasr](https://github.com/dkaraush/tinyasr), the local recognizer and language detector, and its models | `vendor/tinyasr`; the models are downloaded | GPL-3.0-or-later |
| [Silero VAD](https://github.com/snakers4/silero-vad), the voice detector | downloaded with the models | MIT |
| [Rune](https://github.com/anomalyco/rune), the interface | Cargo | MIT |
| [Inter](https://rsms.me/inter/), the Latin typeface | in Rune | OFL-1.1 |
| [Vazirmatn](https://github.com/rastikerdar/vazirmatn), the Persian typeface | `crates/harf/assets` | OFL-1.1 |
| [Lucide](https://lucide.dev), the icons | `crates/harf/src/ui/icons.rs` | ISC |

tinyasr's models were trained mainly on [YODAS](https://huggingface.co/datasets/espnet/yodas3) (CC BY 3.0).
The other Rust crates are in `Cargo.lock`; `cargo tree` lists them.

The pill and hold-to-talk owe something to [Hex](https://github.com/anomalyco/hex) and to Telegram's
own dictation.
