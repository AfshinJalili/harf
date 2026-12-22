#!/usr/bin/env python3
"""The demo film, from a recorded take: demo.py <take folder> <voice folder> <out.mp4>

The take is a screen recording of the real app (demo.mp4) and when each key went down and up
(demo.json). This adds the camera, the key, the captions and the sound."""
import html, json, os, shutil, subprocess, sys
import sound

HERE = os.path.dirname(os.path.abspath(__file__))
take, voices, out = sys.argv[1:4]
log = json.load(open(os.path.join(take, "demo.json")))
CUT = .35            # the first moments of the recording go
END = 4.6            # the end card
at = lambda e: e["t"] - CUT
end = at(log[-1])
length = round(end + END, 2)
downs = [e for e in log if e["what"] == "down"]
ups = [e for e in log if e["what"] == "up"]
wrote = [e for e in log if e["what"] == "written"]
clicks = [e for e in log if e["what"] == "click"]
spaces = [e for e in log if e["what"] == "workspace"]

caps = [
    (.35, "Hold the key and talk."),
    (at(ups[0]) - .1, "Let go. It's written."),
    (at(spaces[0]) + .35, "Persian works the same."),
    (at(downs[2]) - .55, "So do both, in one breath."),
    (at(spaces[1]) + .3, "Any app. The terminal too."),
    (at(clicks[0]) - .5, "Your last dictations, one click away."),
    (at(clicks[2]) + .5, "And a window for everything else."),
]
caps = [(t, caps[i + 1][0] - .12 if i + 1 < len(caps) else end - .1, c) for i, (t, c) in enumerate(caps)]

# The camera: where it looks (in screen points of 1920×1080) and how close.
cam = [(0, 960, 540, 1.0)]
for d, w, y in zip(downs, wrote, (575, 590, 590, 560)):
    cam += [(at(d) - .5, 960, y, 1.1), (at(w) + 1.0, 960, 540, 1.0)]
cam += [(at(clicks[0]) - .2, 1500, 400, 1.22), (at(clicks[2]) + .25, 960, 540, 1.0)]

frame = lambda x, y, s: f"x:{(960 - x) * s + 0:.1f},y:{(540 - y) * s:.1f},scale:{s}"
moves = "\n".join(f'tl.to("#cam",{{{frame(x, min(y, 540 + (540 - 540 / s)), s)},duration:1.1,ease:"power2.inOut"}},{max(0, t):.3f});' for t, x, y, s in cam[1:])
keys = "\n".join(f'tl.to("#key",{{y:7,boxShadow:"0 0 0 #0A0D10,0 0 44px rgba(43,200,183,.55)",borderColor:"#2BC8B7",color:"#2BC8B7",duration:.09}},{at(d):.3f});tl.to("#key",{{y:0,boxShadow:"0 7px 0 #0A0D10,0 16px 30px rgba(0,0,0,.45)",borderColor:"#3C454E",color:"#F6F3EC",duration:.16}},{at(u):.3f});' for d, u in zip(downs, ups))
key_shown = f'tl.fromTo("#keybox",{{opacity:0,y:30}},{{opacity:1,y:0,duration:.5,ease:"power3.out"}},.2);tl.to("#keybox",{{opacity:0,y:20,duration:.35}},{at(clicks[0]) - .7:.3f});'
cap_html = "".join(f'<div class="cap" id="c{i}">{html.escape(c)}</div>' for i, (_, _, c) in enumerate(caps))
cap_js = "\n".join(f'show("#c{i}",{a:.3f},{{d:.4,y:14}});tl.to("#c{i}",{{opacity:0,duration:.18}},{b:.3f});' for i, (a, b, _) in enumerate(caps))

page = f"""<!doctype html><html lang="en"><head><meta charset="utf-8"><title>Harf demo</title><script src="assets/gsap.min.js"></script><link rel="stylesheet" href="base.css">
<style>
body,#root{{width:1920px;height:1080px}}
#cam{{position:absolute;inset:0;transform-origin:50% 50%}} #cam video{{width:1920px;height:1080px;display:block}}
#shade{{position:absolute;left:0;right:0;bottom:0;height:420px;background:radial-gradient(760px 330px at 0 100%,rgba(8,11,14,.86),transparent),radial-gradient(900px 330px at 100% 100%,rgba(8,11,14,.86),transparent)}}
#keybox{{position:absolute;left:64px;bottom:62px}} #key{{font-size:30px;height:74px;padding:0 30px}}
.cap{{position:absolute;right:64px;bottom:68px;width:600px;text-align:right;font-size:34px;font-weight:600;letter-spacing:-.01em;line-height:1.25;opacity:0;text-shadow:0 2px 18px rgba(0,0,0,.6)}}
#endcard{{background:var(--ink);display:flex;flex-direction:column;align-items:center;justify-content:center;opacity:0}}
#endcard h1{{font-size:78px;font-weight:700;letter-spacing:-.03em;margin-top:52px}} #endcard p{{font-size:34px;color:var(--soft);margin-top:18px}} #endcard .url{{font-size:30px;color:var(--firuzeh);margin-top:44px;font-weight:600}}
#endcard small{{position:absolute;bottom:44px;font-size:22px;color:#98A0A8}}
</style></head><body>
<div id="root" data-composition-id="main" data-start="0" data-duration="{length}" data-width="1920" data-height="1080">
<div id="cam"><video id="v" class="clip" data-start="0" data-duration="{end + .7:.3f}" data-media-start="{CUT}" data-track-index="0" src="assets/take.mp4" muted playsinline></video></div>
<div id="shade"></div><div id="keybox"><span id="key" class="key">Right Ctrl</span></div>{cap_html}
<div id="endcard" class="scene"><div id="m"></div><h1>Speak. It's written.</h1><p>Harf. Dictation for Linux, in Persian, English and 71 more languages.</p><div class="url">github.com/AfshinJalili/harf</div>
<small>The real app, working offline. The demo's voice is synthetic, and the mail and chat are demo pages.</small></div>
</div>
<script src="lib.js"></script><script>
{moves}
{keys}
{key_shown}
{cap_js}
const bars=mark($("#m"),170);
tl.to("#endcard",{{opacity:1,duration:.5}},{end:.3f});
speak(bars,{end + .1:.3f},{end + 1.0:.3f});
show("#endcard h1",{end + 1.0:.3f});show("#endcard p",{end + 1.25:.3f});show("#endcard .url",{end + 1.5:.3f});show("#endcard small",{end + 1.7:.3f},{{y:0}});
window.__timelines=window.__timelines||{{}};window.__timelines["main"]=tl;
</script></body></html>"""

work = os.path.join(HERE, "build", "demo")
shutil.rmtree(work, ignore_errors=True)
os.makedirs(os.path.join(work, "assets"))
for f in ("gsap.min.js", "Vazirmatn.ttf", "InterVariable.ttf"):
    shutil.copy(os.path.join(HERE, "assets", f), os.path.join(work, "assets"))
for f in ("base.css", "lib.js"):
    shutil.copy(os.path.join(HERE, "films", f), work)
# Every frame a key frame: the renderer seeks.
subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", os.path.join(take, "demo.mp4"), "-r", "60", "-c:v", "libx264", "-crf", "12", "-g", "1", "-pix_fmt", "yuv420p", "-an", os.path.join(work, "assets", "take.mp4")], check=True)
open(os.path.join(work, "index.html"), "w").write(page)
wav = os.path.join(work, "sound.wav")
v = lambda n: sound.voice(f"{voices}/{n}16.wav", f"{voices}/{n}.wav")
sound.mix(length, [(at(d), v(d["voice"])) for d in downs], [(at(d), "start") for d in downs] + [(at(u), "stop") for u in ups] + [(at(w), "done") for w in wrote], os.path.join(HERE, "assets", "music.wav"), wav)
if "--sound-only" not in sys.argv:
    silent = os.path.join(work, "silent.mp4")
    subprocess.run(["npx", "--yes", "hyperframes@0.10.59", "render", work, "-o", silent, "--fps", "60", "--quality", "high", "--video-frame-format", "png"], check=True, env={**os.environ, "DO_NOT_TRACK": "1", "HYPERFRAMES_NO_TELEMETRY": "1"})
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", silent, "-i", wav, "-map", "0:v", "-map", "1:a", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-shortest", out], check=True)
