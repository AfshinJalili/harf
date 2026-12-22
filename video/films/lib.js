// Motion shared by the films. Everything hangs on one paused timeline that the renderer seeks.
const tl = gsap.timeline({ paused: true });
const $ = (s) => document.querySelector(s);
const show = (s, at, o = {}) => tl.fromTo(s, { opacity: 0, y: o.y ?? 26 }, { opacity: 1, y: 0, duration: o.d ?? .55, ease: "power3.out", stagger: o.stagger ?? 0 }, at);
const hide = (s, at, o = {}) => tl.to(s, { opacity: 0, y: o.y ?? -14, duration: o.d ?? .3, ease: "power2.in" }, at);
// The logo, five bars, sized by its height. Its heights are those in brand/build.py.
const BARS = [184, 52, 88, 52, 184];
function mark(el, h) {
  el.classList.add("mark"); el.style.height = h + "px"; el.style.gap = h * 11 / 184 + "px";
  el.innerHTML = BARS.map((b) => `<i style="width:${h * 28 / 184}px;height:${h * b / 184}px"></i>`).join("");
  return [...el.children];
}
// A voice: the bars move for a while, then settle as the logo.
function speak(bars, from, to, seed = 1) {
  const rnd = (n) => { const x = Math.sin(n * 127.1 + seed * 311.7) * 43758.5453; return x - Math.floor(x); };
  let k = 0;
  for (let t = from; t < to - .12; t += .12, k++) bars.forEach((b, i) => {
    const calm = [.35, .7, 1, .7, .35][i], full = BARS[i] / 184;
    tl.to(b, { scaleY: Math.max(.1, (.16 + .84 * rnd(k * 5 + i) * calm)) / full * (i % 4 ? .62 : .55), duration: .12, ease: "sine.inOut" }, t);
  });
  bars.forEach((b, i) => tl.to(b, { scaleY: 1, duration: .7, ease: "elastic.out(1,.62)" }, to + i * .03));
}
// Words that appear one by one.
function words(el, text, at, step = .11) {
  el.innerHTML = text.split(" ").map((w) => `<span style="display:inline-block;white-space:pre">${w} </span>`).join("");
  tl.fromTo(el.children, { opacity: 0, y: 14 }, { opacity: 1, y: 0, duration: .3, ease: "power2.out", stagger: step }, at);
}
