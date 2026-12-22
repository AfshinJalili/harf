# Working on Harf

You need Rust 1.99 or newer, a C and C++ compiler, CMake and libpulse's headers.

```sh
cargo run -p harf                 # the app
cargo test --workspace            # all tests; they need no microphone, display or key
cargo fmt --all && cargo clippy --workspace --all-targets
```

[docs/architecture.md](docs/architecture.md) says what is where and why.

## Trying things without touching your own Harf

`HARF_HOME=/tmp/h` puts settings, history, models and the socket under one folder. Keep the path short: the socket's name has a limit of about 100 characters.

| Variable | What it does |
| --- | --- |
| `HARF_HOME` | everything Harf keeps, in this folder |
| `HARF_AUDIO_FIXTURE` | a WAV file that plays as the microphone |
| `HARF_SILENT` | no sounds |
| `HARF_LOG_STDERR` | the log on the terminal too |
| `HARF_GEMINI_URL` | another server in Gemini's place, for tests |
| `HARF_TEST_MODELS`, `HARF_TEST_VOICE` | a folder with models and a recording: also runs the tests that really recognize speech |

Pictures of any page, without a display: `harf --snap out.png --scene history`. The names are in `crates/harf/src/scenes.rs`.

## Speech quality

A change to `crates/harf-core/src/engine` needs numbers from before and after. [bench/README.md](bench/README.md) says how.

## Releasing

1. Set the version in `Cargo.toml` and both PKGBUILDs, and write the changelog.
2. `git tag v1.2.3 && git push --tags`. GitHub builds the packages and drafts a release.
3. Try the packages, then publish the draft.
4. In `packaging/aur` and `packaging/aur-bin`: `updpkgsums && makepkg --printsrcinfo > .SRCINFO`, test with `makepkg -si`, and push to the AUR.
