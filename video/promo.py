#!/usr/bin/env python3
"""The promo film: promo.py <wide|tall> <voice folder> <out.mp4>. Pictures come from films/shots (see README.md)."""
import json, os, shutil, subprocess, sys
import sound

HERE = os.path.dirname(os.path.abspath(__file__))
shape, voices, out = sys.argv[1:4]
tall = shape == "tall"
W, H = (1080, 1920) if tall else (1920, 1080)
BAR = 4 * 60 / 92     # the music's bar: scenes change on it
t = dict(type=0, talk=1.5 * BAR, hold=2 * BAR, both=5 * BAR, home=7 * BAR, bench=8.5 * BAR, app=10.5 * BAR, end=12.5 * BAR)
length = round(14.75 * BAR, 2)
marks = list(t.values()) + [length]
nxt = {k: marks[i + 1] for i, k in enumerate(t)}
numbers = json.load(open(os.path.join(HERE, "films", "numbers.json")))
EN = "Hi, Sara! The new build is ready. Could you try it this afternoon and tell me what you think?"
FA = "بعد از ناهار با هم مرورشون کنیم؟"
en_at, mix_at = t["hold"] + .45, t["both"] + .35
en, mix = (sound.voice(f"{voices}/{n}16.wav", f"{voices}/{n}.wav") for n in ("mail", "mix"))
en_len, mix_len = len(en) / sound.R, len(mix) / sound.R

rows = "".join(
    f'<div class="r{" us" if r["us"] else ""}"><span class="n">{r["name"]}</span><span class="track"><i style="width:{100 * r["wer"] / numbers["most"]:.1f}%"></i></span><span class="v">{r["wer"]:.1f}%</span><span class="s">{r["size"]}</span></div>'
    for r in numbers["rows"])

page = f"""<!doctype html><html lang="en"><head><meta charset="utf-8"><title>Harf</title><script src="assets/gsap.min.js"></script><link rel="stylesheet" href="base.css">
<style>
body,#root{{width:{W}px;height:{H}px}}
.scene{{display:flex;flex-direction:column;justify-content:center;padding:{'0 84px' if tall else '0 190px'};opacity:0}}
h1{{font-size:{112 if tall else 138}px;font-weight:720;letter-spacing:-.045em;line-height:1.06}}
h2{{font-size:{66 if tall else 72}px;font-weight:680;letter-spacing:-.035em;line-height:1.15}}
.sub{{font-size:{42 if tall else 38}px;line-height:1.45;color:var(--soft)}}
#s-type{{background:var(--paper);color:var(--ink)}} #caret{{display:inline-block;width:.06em;height:1em;background:var(--deep);vertical-align:-.14em;margin-left:.04em}}
#s-talk{{background:var(--firuzeh);color:var(--ink);{'align-items:flex-start' if tall else 'flex-direction:row;align-items:center;justify-content:space-between'}}} #s-talk h1{{font-size:{230 if tall else 260}px}} #s-talk .mark{{{'margin-top:120px' if tall else ''}}} #s-talk .mark i{{background:var(--ink)!important}}
#s-hold{{background:var(--ink);justify-content:flex-start;padding-top:{300 if tall else 150}px}}
.said{{font-size:{72 if tall else 74}px;font-weight:560;letter-spacing:-.025em;line-height:1.32;min-height:{620 if tall else 400}px}}
#s-hold .foot{{position:absolute;left:{84 if tall else 190}px;right:{84 if tall else 190}px;bottom:{330 if tall else 130}px;display:flex;{'flex-direction:column;gap:70px;align-items:flex-start' if tall else 'align-items:center;justify-content:space-between'}}}
.key{{font-size:{52 if tall else 46}px;height:{128 if tall else 116}px;padding:0 {56 if tall else 50}px;border-radius:24px}}
.steps{{display:flex;gap:.5em;font-size:{58 if tall else 54}px;font-weight:650;letter-spacing:-.03em}} .steps span{{opacity:.28}}
#s-both{{background:var(--deep);color:#fff}} #s-both .sub{{color:#BDE4DE;margin-top:{70 if tall else 56}px}} #both-en,#both-fa{{font-size:{80 if tall else 92}px;font-weight:620;letter-spacing:-.03em;line-height:1.35}} #both-fa{{letter-spacing:0;margin-top:14px}}
#s-home{{background:var(--paper);color:var(--ink)}} #s-home h2{{margin-bottom:{26 if tall else 14}px}} #s-home h2:nth-child(4){{color:var(--deep);margin-top:{60 if tall else 44}px;margin-bottom:0}}
#s-bench{{background:var(--ink)}} #s-bench h2{{margin-bottom:{70 if tall else 52}px}} .r{{display:grid;grid-template-columns:{'1fr auto' if tall else '440px 1fr 130px 210px'};align-items:center;gap:{'10px 20px' if tall else '30px'};margin:{26 if tall else 15}px 0;font-size:{40 if tall else 36}px}}
.r .n{{font-weight:560}} .r .track{{height:{34 if tall else 38}px;{'grid-column:1/3;grid-row:2' if tall else ''}}} .r .track i{{display:block;height:100%;border-radius:8px;background:#4A535C;transform-origin:0 50%}} .r.us .track i{{background:var(--firuzeh)}} .r .v{{text-align:right;font-weight:650;font-variant-numeric:tabular-nums}} .r.us .n,.r.us .v{{color:var(--firuzeh)}} .r .s{{color:var(--soft);text-align:right;{'display:none' if tall else ''}}}
#s-bench small{{color:#7d868f;font-size:{27 if tall else 24}px;margin-top:{56 if tall else 40}px;line-height:1.5}}
#s-app{{background:radial-gradient(circle at 25% 15%,#1b5a56,transparent 55%),radial-gradient(circle at 85% 95%,#6b4a2b,transparent 50%),var(--ink);{'justify-content:flex-start;padding-top:250px' if tall else ''}}}
#s-app .label{{{'height:270px' if tall else 'position:absolute;left:120px;top:0;bottom:0;width:470px;display:flex;align-items:center'}}} #s-app .label h2{{position:absolute;{'' if tall else 'width:470px;font-size:62px'}}}
.win{{position:absolute;{'left:40px;width:1000px;top:640px' if tall else 'right:90px;width:1180px;top:130px'};border-radius:18px;box-shadow:0 50px 120px rgba(0,0,0,.6);opacity:0}}
#s-end{{background:var(--ink);align-items:center;text-align:center}} #s-end h1{{margin-top:70px;font-size:{104 if tall else 112}px}} #s-end .sub{{margin-top:26px}} #s-end .url{{color:var(--firuzeh);font-size:{42 if tall else 38}px;font-weight:620;margin-top:56px}} #s-end small{{position:absolute;bottom:{90 if tall else 46}px;color:#6f7880;font-size:23px}}
</style></head><body><div id="root" data-composition-id="main" data-start="0" data-duration="{length}" data-width="{W}" data-height="{H}">
<div class="scene" id="s-type"><h1><span id="typed"></span><span id="caret"></span></h1></div>
<div class="scene" id="s-talk"><h1>So talk.</h1><div id="m1"></div></div>
<div class="scene" id="s-hold"><div class="said" id="said"></div><div class="foot"><span class="key" id="key">Right Ctrl</span><div class="steps"><span id="st1">Hold a key.</span><span id="st2">Talk.</span><span id="st3">Let go.</span></div></div></div>
<div class="scene" id="s-both"><div id="both-en"></div><div id="both-fa" class="fa"></div><div class="sub">Two languages, one breath. Harf hears the change.</div></div>
<div class="scene" id="s-home"><h2>It runs on your computer.</h2><h2>No account. No cloud.</h2><h2>No internet.</h2><h2>Or use Gemini, with your own key.</h2></div>
<div class="scene" id="s-bench"><h2>{numbers["title"]}</h2>{rows}<small>{numbers["note"]}</small></div>
<div class="scene" id="s-app"><div class="label"><h2 id="l1">Your words, kept and searchable.</h2><h2 id="l2">73 languages. Pick yours.</h2><h2 id="l3">It fits your hands and your apps.</h2></div><img class="win" id="w1" src="assets/history.png"><img class="win" id="w2" src="assets/speech.png"><img class="win" id="w3" src="assets/keys.png"></div>
<div class="scene" id="s-end"><div id="m2"></div><h1>Speak. It's written.</h1><div class="sub">Harf. Free and open source, for Linux.</div><div class="url">github.com/AfshinJalili/harf</div><small>The voices in this film are synthetic.</small></div>
</div><script src="lib.js"></script><script>
const T={json.dumps(t)},N={json.dumps(nxt)};
for(const k in T){{tl.set("#s-"+k,{{opacity:1}},T[k]);if(k!=="end")tl.set("#s-"+k,{{opacity:0}},N[k]);}}
// Typing, with the slip everyone makes.
{{const el=$("#typed"),steps=[];let s="";const add=(x)=>{{for(const c of x){{s+=c;steps.push(s)}}}},del=(n)=>{{while(n--){{s=s.slice(0,-1);steps.push(s)}}}};
add("You talk faster than you tpye");steps.push(s,s,s);del(3);add("ype.");
const o={{i:0}},from=.25,to={t["talk"] - .55:.3f};tl.to(o,{{i:steps.length-1,duration:to-from,ease:"none",onUpdate:()=>{{el.textContent=steps[Math.round(o.i)]||""}}}},from);
for(let x=0;x<{t["talk"]:.2f};x+=.5){{tl.set("#caret",{{opacity:x%1<.5?1:.15}},x)}}}}
const b1=mark($("#m1"),{420 if tall else 460});tl.fromTo("#s-talk h1",{{y:60}},{{y:0,duration:.45,ease:"expo.out"}},T.talk);speak(b1,T.talk,N.talk+.3,3);
show("#key",T.hold+.05,{{d:.35}});tl.to("#key",{{y:9,boxShadow:"0 0 0 #0A0D10,0 0 70px rgba(43,200,183,.6)",borderColor:"#2BC8B7",color:"#2BC8B7",duration:.09}},{en_at:.3f});
tl.to("#key",{{y:0,boxShadow:"0 7px 0 #0A0D10,0 16px 30px rgba(0,0,0,.45)",borderColor:"#3C454E",color:"#F6F3EC",duration:.16}},{en_at + en_len + .1:.3f});
words($("#said"),{json.dumps(EN)},{en_at + .55:.3f},{(en_len - .7) / 19:.4f});
[["#st1",{en_at:.3f}],["#st2",{en_at + .7:.3f}],["#st3",{en_at + en_len + .1:.3f}]].forEach(([s,a])=>tl.to(s,{{opacity:1,duration:.2}},a));
words($("#both-en"),"I just sent you the slides.",{mix_at + .4:.3f},.24);words($("#both-fa"),{json.dumps(FA, ensure_ascii=False)},{mix_at + 2.15:.3f},.22);show("#s-both .sub",{mix_at + 3.4:.3f});
document.querySelectorAll("#s-home h2").forEach((h,i)=>show(h,T.home+[.02,.652,1.304,2.1][i],{{d:.4}}));
show("#s-bench h2",T.bench+.02,{{d:.4}});tl.fromTo(".r .track i",{{scaleX:0}},{{scaleX:1,duration:.9,ease:"power3.out",stagger:.13}},T.bench+.3);show(".r .n,.r .v,.r .s",T.bench+.2,{{d:.4,y:0}});show("#s-bench small",T.bench+1.2,{{y:0}});
[1,2,3].forEach((i)=>{{const a=T.app+(i-1)*{2 * BAR / 3:.3f};tl.fromTo("#w"+i,{{opacity:0,y:70,scale:.985}},{{opacity:1,y:0,scale:1,duration:.5,ease:"expo.out"}},a);show("#l"+i,a+.05,{{d:.35}});if(i<3)tl.to("#l"+i,{{opacity:0,duration:.12}},a+{2 * BAR / 3:.3f}-.1)}});
const b2=mark($("#m2"),{250 if tall else 220});speak(b2,T.end,T.end+1.1,7);show("#s-end h1",T.end+1.15);show("#s-end .sub",T.end+1.45);show("#s-end .url",T.end+1.75);show("#s-end small",T.end+2.1,{{y:0}});
window.__timelines=window.__timelines||{{}};window.__timelines["main"]=tl;
</script></body></html>"""

work = os.path.join(HERE, "build", "promo-" + shape)
shutil.rmtree(work, ignore_errors=True)
os.makedirs(os.path.join(work, "assets"))
for f in ("gsap.min.js", "Vazirmatn.ttf", "InterVariable.ttf"):
    shutil.copy(os.path.join(HERE, "assets", f), os.path.join(work, "assets"))
for f in ("history", "speech", "keys"):
    shutil.copy(os.path.join(HERE, "films", "shots", f + ".png"), os.path.join(work, "assets"))
for f in ("base.css", "lib.js"):
    shutil.copy(os.path.join(HERE, "films", f), work)
open(os.path.join(work, "index.html"), "w").write(page)
wav, silent = os.path.join(work, "sound.wav"), os.path.join(work, "silent.mp4")
sound.mix(length, [(en_at, en), (mix_at, mix)], [(en_at, "start"), (en_at + en_len + .1, "stop"), (en_at + en_len + .5, "done"), (mix_at, "start"), (mix_at + mix_len + .1, "stop")], os.path.join(HERE, "assets", "music.wav"), wav, music_gain=.62)
if "--no-render" not in sys.argv:
    subprocess.run(["npx", "--yes", "hyperframes@0.10.59", "render", work, "-o", silent, "--fps", "60", "--quality", "high"], check=True, env={**os.environ, "DO_NOT_TRACK": "1", "HYPERFRAMES_NO_TELEMETRY": "1"})
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", silent, "-i", wav, "-map", "0:v", "-map", "1:a", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-shortest", out], check=True)
