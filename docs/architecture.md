# How Harf works

Harf is one program written in Rust. `harf` opens the window of the copy that is running, or starts one. `harf <command>` sends that copy a request over a socket.

```mermaid
flowchart LR
  key[Your key<br>Hyprland, Sway or portal] --> gesture[gesture<br>hold, tap or combo?]
  gesture --> ctl[dictation<br>one at a time]
  mic[Microphone<br>PulseAudio, 16 kHz] --> ctl
  ctl --> engine{engine}
  engine --> local[local<br>tinyasr]
  engine --> gemini[gemini<br>live + cleanup]
  gemini -. can't be reached .-> local
  local & gemini --> tidy[tidy and words]
  tidy --> insert[insert<br>clipboard + paste]
  tidy --> history[(history)]
  ctl --> pill[pill, tray, panel, window]
```

## The three crates

| Crate | What's in it |
| --- | --- |
| `harf-core` | Everything that needs no desktop: the engines, tidying, words, history, settings, models, the socket's messages. |
| `harf` | The app: keys, microphone, pasting, sounds, tray and the interface, drawn with [Rune](https://github.com/anomalyco/rune). |
| `harf-bench` | Runs an engine over recordings and scores it. |

`vendor/tinyasr` is a copy of Telegram's recognizer at a fixed commit, with a few small additions marked `Harf:`.

## Decisions worth knowing

**The microphone opens when the key goes down, before Harf knows what you want.** A key like Right Ctrl may turn out to be Ctrl+C. Until that's clear nothing shows and nothing is sent. If it was a dictation, its first word is already there; if not, the audio is thrown away. `gesture.rs` is a small state machine without clocks of its own, so tests can walk through every order of events.

**Pasting instead of typing.** Typing characters through a virtual keyboard breaks on layouts that lack them, Persian first. Harf puts the text on the clipboard, sends Ctrl+V (Ctrl+Shift+V in terminals) through a virtual keyboard that carries its own layout, and puts the old clipboard back a moment later, unless you copied something else in the meantime.

**Which language is it?** Speech is cut at pauses and heard in overlapping windows of 2.5 seconds. For each window a small detector says how likely each of *your* languages is. If it isn't sure, the recognizer reads the window in each language, and how sure it is of its own words counts too. The likeliest sequence wins, where changing in the middle of a phrase costs more than changing at a pause (`settle` in `engine/local.rs`). Runs are cut at the quietest moment near the change and each is written in its language. Results are kept, so a long dictation doesn't get slower.

**Nothing said is dropped quietly.** A stretch of speech that gave no words is tried again in your other languages. If an engine fails, the recording stays in the history until it has been written. If Gemini can't be reached, the local engine writes it and the pill shows that with an icon.

**Cleanup is optional and has a deadline.** The model that cleans up Gemini's transcript is told to treat it as a text to correct, not as a request to answer. If its answer is much longer or shorter than what was heard, or doesn't come within about 5.5 seconds, Harf uses the transcript as it was.

**The history is a folder of small files.** One JSON file per dictation, written whole and then renamed into place. A power cut costs at most the entry being written.

## What goes where

| | |
| --- | --- |
| `~/.config/harf/` | settings, words, and the API key (only you can read it) |
| `~/.local/state/harf/` | history, statistics, the log |
| `~/.local/share/harf/models/` | speech models |
| `$XDG_RUNTIME_DIR/harf/control.sock` | the socket |

## Desktops

| | Shortcut | Pasting |
| --- | --- | --- |
| Hyprland | bound at runtime, bare modifiers too | yes |
| Sway | bound at runtime over its socket. It never says when a bare modifier is let go after another key joined, so those are tapped | yes |
| others | the GlobalShortcuts portal, if the desktop has it | text goes to the clipboard where there's no virtual keyboard |

GNOME lets nothing float above the windows and no background app set the clipboard. There a notification takes the pill's place, because a window would take the focus from the one you're writing in, and the text goes to the clipboard through XWayland, which GNOME does listen to.
