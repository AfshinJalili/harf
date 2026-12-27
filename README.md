<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="brand/lockup-both-color-dark.svg">
  <img src="brand/lockup-both-color.svg" alt="Harf, حرف" width="380">
</picture>

### Speak. It's written.

Hold a key in any app on Linux, talk, and let go. Harf writes what you said where your cursor is.
It runs on your own computer, and it's at home in Persian, English, and both in one sentence.
There's an Android app too.

[Install on Linux](#install) · [Install on Android](#android) · [Watch it](#watch-it) · [How good is it?](#how-good-is-it) · [فارسی](README.fa.md)

[![Harf writing a message in English and Persian](docs/video/demo.webp)](docs/video/demo.mp4)

<sub>The real app, on its offline engine. [The full demo with sound](docs/video/demo.mp4) is a minute long.</sub>

</div>

## What it does

- **Writes in any app.** Mail, chat, editor, terminal. Your clipboard is put back afterwards.
- **Works without the internet.** Speech is recognized on your computer by [tinyasr](https://github.com/dkaraush/tinyasr) (73 languages, 30 to 45 MB each). For Persian and English, you can also turn on optional **accurate models** (1.66 GB each, Vulkan GPU or CPU) that roughly cut offline errors in half.
- **Or uses Gemini.** With your own API key: live transcription paired with the local recognizer, then a cleanup pass that fixes slips and gets names right. If Gemini can't be reached, the local engine takes over.
- **Follows you from one language to another.** Say half the sentence in English and half in Persian. Harf hears the change and writes each in its own script.
- **Shows the words while you talk,** in a small pill that never takes the focus.
- **Keeps what you said.** A searchable history, on your computer only. If something fails, the recording is kept and you can try again.
- **Learns your words.** Names and terms, spelled your way, on both engines.
- **Knows how to write.** Say "new line" or "نقطه سر خط". Persian half-spaces, Persian or Latin digits, filler words taken out.
- **Changes per app.** Gemini in the editor, local in the chat, off in the password manager.

<table>
  <tr>
    <td><img src="docs/images/home.png" alt="Home: the shortcut, a field to try it, and your numbers"></td>
    <td><img src="docs/images/history.png" alt="History: every dictation, with its app and length"></td>
  </tr>
  <tr>
    <td><img src="docs/images/speech.png" alt="Speech: on this computer or Gemini, and your languages"></td>
    <td><img src="docs/images/home-fa.png" alt="The whole interface in Persian, from right to left"></td>
  </tr>
</table>

## Install

### Linux

| | |
| --- | --- |
| **Any distribution** | `curl -fsSL https://github.com/AfshinJalili/harf/releases/latest/download/install.sh \| sh` |
| **Arch, Omarchy** | the line above, or as a package: `git clone https://github.com/AfshinJalili/harf && cd harf/packaging/aur-bin && makepkg -si` |
| **Debian 12, Ubuntu 22.04 and newer** | the `amd64.deb` from [the latest release](https://github.com/AfshinJalili/harf/releases/latest), then `sudo apt install ./harf_*_amd64.deb` |
| **Fedora, openSUSE** | the `x86_64.rpm` from [the latest release](https://github.com/AfshinJalili/harf/releases/latest), then `sudo dnf install ./harf-*.x86_64.rpm` |
| **Without installing** | the `x86_64.AppImage` from [the latest release](https://github.com/AfshinJalili/harf/releases/latest) |
| **ARM** | the first line works there too, and [each package](https://github.com/AfshinJalili/harf/releases/latest) has an ARM one |

Then start **Harf** from your launcher. Five short steps later you're dictating.

The installer puts Harf in `~/.local` without root. The same line with `| sh -s uninstall` at the end takes it away again.

### Which desktops?

| Desktop | Shortcut | Writes at the cursor |
| --- | --- | --- |
| **Hyprland** | any key, Right Ctrl alone too | yes |
| **Sway** | any key; a bare modifier like Right Ctrl is tapped, not held | yes |
| **KDE Plasma** | one with a modifier, like Ctrl+Alt+Space; KDE asks you once | on the clipboard, you press Ctrl+V |
| **GNOME** 48 and newer | the same | the same, and notifications stand in for the pill |
| Others | bind `harf toggle` yourself | on the clipboard, you press Ctrl+V |

Harf was made on Hyprland and tested there, on Sway, on GNOME 51 and on KDE's KWin. GNOME shows the tray icon only with the AppIndicator extension, which Ubuntu has. Harf needs Wayland, and PipeWire or PulseAudio.

### Android

**[Download harf-android.apk](https://github.com/AfshinJalili/harf/releases/latest/download/harf-android.apk)** on your phone and open it. Android 8 or newer.

1. Your browser asks whether it may install apps. Allow it.
2. Open Harf and follow the setup. It downloads a speech model of about 35 MB, or takes your Gemini key.
3. For the button that appears next to any text field, turn on Harf under Accessibility. If Android says the setting is restricted, open the app's info page, tap **⋮**, then **Allow restricted settings**, and try again. Harf shows these steps too.

You can skip step 3 and use the **Harf Voice** keyboard instead. It needs no accessibility permission.

The phone has the fast models, not the accurate ones. [More about the app](mobile/README.md).

<img src="docs/images/android.png" alt="Harf's home screen on a phone" width="300">

## Use it

**Hold** your key while you talk, or **tap** it to start and tap again to finish. Both work without choosing. A bare modifier like Right Ctrl is for holding, so Ctrl+C stays Ctrl+C. Escape throws the recording away (on Hyprland and Sway; elsewhere it's `harf cancel`).

The tray icon opens a panel with your last dictations. Click one to copy it.

Everything also works from a terminal or your own key bindings:

```sh
harf toggle                       # start, or stop and write
harf transcribe talk.wav          # write what's said in a recording
harf history proposal             # find that thing you said last week
harf words add "Hyprland = hyper land"
harf doctor                       # check the desktop, microphone, shortcut and models
```

`harf help` lists the rest.

## How good is it?

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/bench-dark.svg">
  <img src="docs/images/bench-light.svg" alt="Words written wrong, of every 100: in Persian, Harf fast 8.4, Harf accurate 6.1, Harf with Gemini 5.8, Whisper large-v3-turbo 23.6. In mixed speech 9.5, 5.7, 4.9 and 54.8. In English 9.6, 4.5, 4.2 and 5.1.">
</picture>

260 recordings of people reading, the same for everyone. Even Harf's 36 MB fast engine beats Whisper's 1.6 GB by a wide margin in Persian and mixed speech. Turn on Harf's optional **accurate local models** and it leads Whisper large-v3-turbo in English too (4.5% vs 5.1%), still fully offline. With Gemini, Harf leads everywhere.

On a 2020 laptop, without the GPU, the text is there 0.6 to 0.8 seconds after you let go of the key, or in about a second when you changed language. Whisper small needs about 6 seconds, large-v3-turbo about 25.

[bench/](bench) has the method, every transcript, and what these numbers don't say.

## Watch it

| | |
| --- | --- |
| [![Demo](docs/video/demo-poster.jpg)](docs/video/demo.mp4) | [![Film](docs/video/promo-poster.jpg)](docs/video/promo.mp4) |
| **[The demo](docs/video/demo.mp4)**, 1 min: a mail, a chat, a commit message, and the app itself | **[The film](docs/video/promo.mp4)**, 38 s, also [upright](docs/video/promo-vertical.mp4) |
| [![Setup](docs/video/setup-poster.jpg)](docs/video/setup.mp4) | [![Two languages](docs/video/switch-poster.jpg)](docs/video/switch.mp4) |
| **[From nothing to the first dictation](docs/video/setup.mp4)**, 45 s | **[Two languages, one sentence](docs/video/switch.mp4)**, 13 s |

The apps on screen are demo pages and the voice is synthetic. Harf itself is recorded as it is, in real time.

## Your voice stays yours

- On the local engine nothing leaves your computer. The only connection Harf makes is to download a speech model you asked for, and each download is checked against a known fingerprint.
- On Gemini, your recording goes to Google with your key. So do your own words, and the name of the app and the title of the window you're writing in, for it to go by, unless you turn off "Tell it which window it's for".
- No account, no telemetry, no analytics.
- Your key is in a file only you can read. Recordings are deleted once they're written, unless you choose to keep them.

## Build it

```sh
sudo pacman -S rust clang cmake libpulse shaderc spirv-headers vulkan-headers vulkan-icd-loader     # or your distribution's names for them
git clone https://github.com/AfshinJalili/harf && cd harf
cargo run --release -p harf
```

[CONTRIBUTING.md](CONTRIBUTING.md) has the rest, and [docs/architecture.md](docs/architecture.md) explains how it works and why.

## Thanks

To [tinyasr](https://github.com/dkaraush/tinyasr) for speech recognition this good in 30 MB, to [Rune](https://github.com/anomalyco/rune) for the interface, to [Hex](https://github.com/anomalyco/hex) for showing how good dictation can feel, and to [Vazirmatn](https://github.com/rastikerdar/vazirmatn) and [Inter](https://rsms.me/inter/) for the letters.

حرف (*harf*) means both "speech" and "letter".

[GPL-3.0-or-later](LICENSE). [What Harf is built on](THIRD_PARTY.md).
