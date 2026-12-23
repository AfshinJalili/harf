#!/usr/bin/env python3
"""Draws docs/images/bench-{light,dark}.svg from the results: chart.py [harf-bench binary]"""
import os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "docs", "images")
BENCH = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "../target/release/harf-bench")
ENGINES = [("local", "Harf, fast (local)", True), ("accurate", "Harf, accurate (local)", True), ("gemini", "Harf, with Gemini", True), ("whisper-large-v3-turbo", "Whisper large-v3-turbo", False),
           ("whisper-small", "Whisper small", False), ("whisper-tiny", "Whisper tiny", False)]
PANELS = [("fa", "Persian"), ("fresh", "Persian and English in one recording"), ("en", "English")]


def score(name, engine):
    """(word error rate, median wait in ms) of an engine over a list."""
    file = os.path.join(HERE, "results", f"{name}.{engine}.jsonl")
    if not os.path.exists(file) or not os.path.getsize(file):
        return None
    row = subprocess.run([BENCH, "score", os.path.join(HERE, "data", f"{name}.tsv"), file], capture_output=True, text=True, check=True).stdout.splitlines()[1]
    numbers = re.findall(r"([\d.]+)%", row)
    return float(numbers[0]), int(re.search(r"(\d+) ms", row)[1])


def draw(mode):
    ink, soft, track, other, ours = dict(light=("#12161B", "#5B636B", "#E9E5DB", "#A3A9AF", "#0E9384"), dark=("#F6F3EC", "#A9AFB6", "#232A31", "#69727B", "#2BC8B7"))[mode]
    w, left, right, y, parts = 860, 230, 70, 0, []
    text = lambda x, y, s, size, fill, weight=400, anchor="start": f'<text x="{x}" y="{y}" font-size="{size}" fill="{fill}" font-weight="{weight}" text-anchor="{anchor}">{s}</text>'
    parts.append(text(0, 20, "Words written wrong, of every 100 spoken", 18, ink, 650))
    parts.append(text(0, 42, "Lower is better. Read by people, from Google's FLEURS test set.", 13.5, soft))
    y = 74
    most = max(s[0] for n, _ in PANELS for e, *_ in ENGINES if (s := score(n, e)))
    scale = (w - left - right) / most
    for name, title in PANELS:
        parts.append(text(0, y + 4, title, 14.5, ink, 650))
        y += 18
        for engine, label, us in ENGINES:
            s = score(name, engine)
            if not s:
                continue
            width = s[0] * scale
            parts.append(text(0, y + 13, label, 13.5, ink if us else soft, 600 if us else 400))
            parts.append(f'<path d="M{left} {y}h{width - 4:.1f}a4 4 0 0 1 4 4v8a4 4 0 0 1 -4 4H{left}z" fill="{ours if us else other}"><title>{label}: {s[0]:.1f}%</title></path>')
            parts.append(text(left + width + 8, y + 13, f"{s[0]:.1f}", 13.5, ink if us else soft, 650 if us else 400))
            y += 22
        parts.append(f'<path d="M{left} {y - 22 * sum(score(name, e) is not None for e, *_ in ENGINES) - 2}V{y - 4}" stroke="{track}"/>')
        y += 22
    font = "Inter, -apple-system, 'Segoe UI', 'Noto Sans', sans-serif"
    open(os.path.join(OUT, f"bench-{mode}.svg"), "w").write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {y - 8}" width="{w}" font-family="{font}" role="img" aria-label="Word error rates of Harf and Whisper">{"".join(parts)}</svg>\n')


for mode in ("light", "dark"):
    draw(mode)
