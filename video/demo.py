#!/usr/bin/env python3
"""The films of the real app, from recorded takes. A take is a folder with a screen recording and a log of
what happened when (see README.md).

demo.py demo   <take> <voices> <out.mp4>    a mail, a chat, a commit message, the app
demo.py switch <take> <voices> <out.mp4>    only the sentence in two languages
demo.py setup  <take> <voices> <out.mp4>    the first run"""
import json, os, sys
from screen import HERE, cut, render, when
import sound

kind, take, voices, out = sys.argv[1:5]
log = json.load(open(os.path.join(take, ("setup" if kind == "setup" else "demo") + ".json")))
source = os.path.join(take, ("setup" if kind == "setup" else "demo") + ".mp4")
of = lambda what: [e for e in log if e["what"] == what]
say = lambda n: sound.voice(f"{voices}/{n}16.wav", f"{voices}/{n}.wav")
downs, ups, wrote, clicks, last = of("down"), of("up"), of("written"), of("click"), log[-1]["t"]
video = os.path.join(HERE, "build", kind + "-take.mp4")
SMALL = "The real app, working offline. The demo's voice is synthetic, and the mail and chat are demo pages."
badge = key_until = None

if kind == "demo":
    pieces = [(.35, last, 1)]
    at = lambda e, d=0: when(pieces, e["t"]) + d
    end = at(log[-1])
    spaces = of("workspace")
    caps = [
        (.35, "Hold the key and talk."),
        (at(ups[0], -.1), "Let go. It's written."),
        (at(spaces[0], .35), "Persian works the same."),
        (at(downs[2], -.55), "So do both, in one breath."),
        (at(spaces[1], .3), "Any app. The terminal too."),
        (at(clicks[0], -.5), "Your last dictations, one click away."),
        (at(clicks[2], .5), "And a window for everything else."),
    ]
    cam = []
    for d, w, y in zip(downs, wrote, (575, 590, 590, 560)):
        cam += [(at(d, -.5), 960, y, 1.1), (at(w, 1.0), 960, 540, 1.0)]
    cam += [(at(clicks[0], -.2), 1500, 400, 1.22), (at(clicks[2], .25), 960, 540, 1.0)]
    key_until, card = at(clicks[0], -.7), 4.6
elif kind == "switch":
    downs, ups, wrote = downs[2:3], ups[2:3], wrote[2:3]
    pieces = [(downs[0]["t"] - .9, of("send")[1]["t"] + 1.6, 1)]
    at = lambda e, d=0: when(pieces, e["t"]) + d
    end = when(pieces, pieces[0][1])
    caps = [(.3, "Start in English,"), (at(downs[0], 2.35), "finish in Persian."), (at(wrote[0], .1), "Each in its own script.")]
    cam = [(0, 960, 690, 1.42)]
    card = 3.6
else:
    d0, d1 = of("download")[0]["t"] + 1.2, of("downloaded")[0]["t"] - .3
    speed = max(1, round((d1 - d0) / 2.4))
    pieces = [(.3, d0, 1), (d0, d1, speed), (d1, last, 1)]
    at = lambda e, d=0: when(pieces, e["t"]) + d
    end = at(log[-1])
    mic = of("microphone")[0]
    caps = [
        (.4, "The first start."),
        (at(clicks[1], -.6), "Say which languages you speak."),
        (at(of("download")[0], .1), f"One download of 36 MB. That's all it needs."),
        (at(mic, .2), "Check the microphone."),
        (at(clicks[4], .3), "Choose your key."),
        (at(clicks[6], .3), "And talk."),
        (at(ups[0], .1), "That's the whole setup."),
        (at(downs[1], -.1), "Now in Persian."),
    ]
    cam = [(at(clicks[0], .6), 960, 520, 1.12), (at(clicks[6], 0), 960, 560, 1.0), (at(downs[0], -.6), 1100, 640, 1.2)]
    badge = (when(pieces, d0), when(pieces, d1), f"{speed}× faster")
    card = 4.2
    SMALL = "The real app, from an empty folder. Only the download is sped up. The voice is synthetic."

caps = [(t, caps[i + 1][0] - .14 if i + 1 < len(caps) else end - .1, c) for i, (t, c) in enumerate(caps)]
cut(source, pieces, video)
spoken = [(at(d), say(d["voice"])) for d in downs]
if kind == "setup":
    spoken.append((at(mic), say("hello")))
t = lambda es: [at(e) for e in es]
render(kind, video, end, card, t(downs), t(ups), t(wrote), caps, cam, spoken, SMALL, out, badge, key_until)
