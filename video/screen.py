"""Films of the real app: a screen recording and what happened when, with a camera, the key, captions and sound."""
import html, os, shutil, subprocess
import sound

HERE = os.path.dirname(os.path.abspath(__file__))
HF = {**os.environ, "DO_NOT_TRACK": "1", "HYPERFRAMES_NO_TELEMETRY": "1"}


def render(name, video, end, card, downs, ups, wrote, caps, cam, voices, small, out, badge=None, key_until=None):
    """end: when the recording gives way to the end card, which stays `card` seconds.
    downs, ups, wrote: times of the key and the text. caps: [(from, to, words)].
    cam: [(time, x, y, zoom)], in points of the 1920×1080 screen. voices: [(time, samples)]."""
    length = round(end + card, 2)
    frame = lambda x, y, s: f"x:{(960 - x) * s:.1f},y:{(540 - y) * s:.1f},scale:{s}"
    moves = "\n".join(f'tl.to("#cam",{{{frame(x, min(y, 1080 - 540 / s), s)},duration:1.1,ease:"power2.inOut"}},{max(0, t):.3f});' for t, x, y, s in cam)
    keys = "\n".join(f'tl.to("#key",{{y:7,boxShadow:"0 0 0 #0A0D10,0 0 44px rgba(43,200,183,.55)",borderColor:"#2BC8B7",color:"#2BC8B7",duration:.09}},{d:.3f});tl.to("#key",{{y:0,boxShadow:"0 7px 0 #0A0D10,0 16px 30px rgba(0,0,0,.45)",borderColor:"#3C454E",color:"#F6F3EC",duration:.16}},{u:.3f});' for d, u in zip(downs, ups))
    key_from = max(.2, downs[0] - 1.6)
    key_shown = f'tl.fromTo("#keybox",{{opacity:0,y:30}},{{opacity:1,y:0,duration:.5,ease:"power3.out"}},{key_from:.3f});' + (f'tl.to("#keybox",{{opacity:0,y:20,duration:.35}},{key_until:.3f});' if key_until else "")
    cap_html = "".join(f'<div class="cap{" left" if key_from > b else ""}" id="c{i}">{html.escape(c)}</div>' for i, (_, b, c) in enumerate(caps))
    cap_js = "\n".join(f'show("#c{i}",{a:.3f},{{d:.4,y:14}});tl.to("#c{i}",{{opacity:0,duration:.18}},{b:.3f});' for i, (a, b, _) in enumerate(caps))
    fast = f'<div id="badge">{badge[2]}</div>' if badge else ""
    fast_js = f'show("#badge",{badge[0]:.3f},{{d:.25,y:0}});tl.to("#badge",{{opacity:0,duration:.2}},{badge[1]:.3f});' if badge else ""
    page = f"""<!doctype html><html lang="en"><head><meta charset="utf-8"><title>Harf</title><script src="assets/gsap.min.js"></script><link rel="stylesheet" href="base.css">
<style>
body,#root{{width:1920px;height:1080px}}
#cam{{position:absolute;inset:0;transform-origin:50% 50%}} #cam video{{width:1920px;height:1080px;display:block}}
#shade{{position:absolute;left:0;right:0;bottom:0;height:420px;background:radial-gradient(700px 250px at 0 100%,rgba(8,11,14,.88),transparent),radial-gradient(880px 250px at 100% 100%,rgba(8,11,14,.88),transparent)}}
#keybox{{position:absolute;left:64px;bottom:62px;opacity:0}} #key{{font-size:30px;height:74px;padding:0 30px}}
#badge{{position:absolute;left:50%;top:92px;transform:translateX(-50%);opacity:0;font-size:28px;font-weight:650;padding:10px 24px;border-radius:99px;background:rgba(18,22,27,.92);border:1.5px solid #3C454E}}
.cap{{position:absolute;right:64px;bottom:68px;width:700px;text-align:right;font-size:36px;font-weight:620;letter-spacing:-.015em;line-height:1.25;opacity:0;text-shadow:0 2px 18px rgba(0,0,0,.7)}}
#root .left{{left:64px;right:auto;text-align:left}}
#endcard{{background:var(--ink);display:flex;flex-direction:column;align-items:center;justify-content:center;opacity:0}}
#endcard h1{{font-size:78px;font-weight:700;letter-spacing:-.03em;word-spacing:.08em;margin-top:52px}} #endcard p{{font-size:34px;color:var(--soft);margin-top:18px}} #endcard .url{{font-size:30px;color:var(--firuzeh);margin-top:44px;font-weight:600}}
#endcard small{{position:absolute;bottom:44px;font-size:22px;color:#98A0A8}}
</style></head><body>
<div id="root" data-composition-id="main" data-start="0" data-duration="{length}" data-width="1920" data-height="1080">
<div id="cam"><video id="v" class="clip" data-start="0" data-duration="{end + .7:.3f}" data-track-index="0" src="assets/take.mp4" muted playsinline></video></div>
<div id="shade"></div>{fast}<div id="keybox"><span id="key" class="key">Right Ctrl</span></div>{cap_html}
<div id="endcard" class="scene"><div id="m"></div><h1>Speak. It's written.</h1><p>Harf. Dictation for Linux, in Persian, English and 71 more languages.</p><div class="url">github.com/AfshinJalili/harf</div>
<small>{html.escape(small)}</small></div>
</div>
<script src="lib.js"></script><script>
{moves}
{keys}
{key_shown}
{cap_js}
{fast_js}
const bars=mark($("#m"),170);
tl.to("#endcard",{{opacity:1,duration:.5}},{end:.3f});
speak(bars,{end + .1:.3f},{end + 1.0:.3f});
show("#endcard h1",{end + 1.0:.3f});show("#endcard p",{end + 1.25:.3f});show("#endcard .url",{end + 1.5:.3f});show("#endcard small",{end + 1.7:.3f},{{y:0}});
window.__timelines=window.__timelines||{{}};window.__timelines["main"]=tl;
</script></body></html>"""
    work = os.path.join(HERE, "build", name)
    os.makedirs(os.path.join(work, "assets"), exist_ok=True)
    for f in ("gsap.min.js", "Vazirmatn.ttf", "InterVariable.ttf"):
        shutil.copy(os.path.join(HERE, "assets", f), os.path.join(work, "assets"))
    for f in ("base.css", "lib.js"):
        shutil.copy(os.path.join(HERE, "films", f), work)
    shutil.copy(video, os.path.join(work, "assets", "take.mp4"))
    open(os.path.join(work, "index.html"), "w").write(page)
    wav, silent = os.path.join(work, "sound.wav"), os.path.join(work, "silent.mp4")
    sound.mix(length, voices, [(t, "start") for t in downs] + [(t, "stop") for t in ups] + [(t, "done") for t in wrote], os.path.join(HERE, "assets", "music.wav"), wav)
    subprocess.run(["npx", "--yes", "hyperframes@0.10.59", "render", work, "-o", silent, "--fps", "60", "--quality", "high", "--video-frame-format", "png"], check=True, env=HF)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", silent, "-i", wav, "-map", "0:v", "-map", "1:a", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-shortest", out], check=True)


def cut(source, pieces, to):
    """Joins pieces [(from, to, speed)] of a recording, with every frame a key frame: the renderer seeks."""
    graph = "".join(f"[0:v]trim={a}:{b},setpts=(PTS-STARTPTS)/{s},fps=60[p{i}];" for i, (a, b, s) in enumerate(pieces))
    graph += "".join(f"[p{i}]" for i in range(len(pieces))) + f"concat=n={len(pieces)}:v=1[v]"
    os.makedirs(os.path.dirname(to), exist_ok=True)
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", source, "-filter_complex", graph, "-map", "[v]", "-c:v", "libx264", "-crf", "12", "-g", "1", "-pix_fmt", "yuv420p", "-an", to], check=True)


def when(pieces, t):
    """Where a moment of the recording is after `cut`."""
    at = 0
    for a, b, s in pieces:
        if t < a:
            return at
        if t <= b:
            return at + (t - a) / s
        at += (b - a) / s
    return at
