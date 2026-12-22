# The films

| Film | Made by |
| --- | --- |
| demo, switch, setup | `demo.py`, from recordings of the real app |
| promo, wide and tall | `promo.py`, from the pictures in `films/shots` and the scores in `films/numbers.json` |

The screen films show Harf as it runs, at its real speed. `demo.py` adds the camera, the key, the captions, the sound and the end card. The places in the timeline come from a file the recording writes next to itself: when the key went down and up, and when the text arrived.

The voices are synthetic (Gemini text-to-speech). They are played into the app as its microphone, and laid under the picture at the moment the app heard them. The apps on screen are the pages in `stage/`. The music (`music.py`) and the app's chimes (`sound.py`) are computed, not sampled, so there's nothing to license.

To render you need `uv`, `ffmpeg`, Node, and GSAP, whose licence doesn't let it be part of this repository:

```sh
curl -L https://cdn.jsdelivr.net/npm/gsap@3.14.2/dist/gsap.min.js -o assets/gsap.min.js
uv run --with numpy python music.py 45 assets/music.wav
uv run --with numpy python promo.py wide <voices> out/promo.mp4
uv run --with numpy python promo.py tall <voices> out/promo-vertical.mp4
uv run --with numpy python demo.py demo <take> <voices> out/demo.mp4
```

`<take>` is a folder with the recording and its log (`demo.mp4` and `demo.json`), `<voices>` a folder with each line twice: as spoken (`mail.wav`) and at 16 kHz as the app heard it (`mail16.wav`).

`publish.sh` then takes them to `docs/video`, smaller and with posters.
