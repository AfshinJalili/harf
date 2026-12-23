#!/usr/bin/env python3
"""Prints the tables of README.md from the results: report.py [harf-bench binary]"""
import os, re, subprocess, sys

HERE = os.path.dirname(os.path.abspath(__file__))
BENCH = sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "../target/release/harf-bench")
NAMES = {"local": "**Harf, on this computer** (fast)", "accurate": "**Harf, on this computer** (accurate)", "gemini-raw": "**Harf with Gemini**, cleanup off", "gemini": "**Harf with Gemini**", "whisper-large-v3-turbo": "Whisper large-v3-turbo",
         "whisper-small": "Whisper small", "whisper-tiny": "Whisper tiny"}
LISTS = {"fa": "Persian", "en": "English", "fresh": "Changing language halfway", "switch": "The same, the list Harf was tuned on", "inserted": "A sentence of the other language in between"}

for name, title in LISTS.items():
    files = [(e, os.path.join(HERE, "results", f"{name}.{e}.jsonl")) for e in NAMES]
    files = [(e, f) for e, f in files if os.path.exists(f) and os.path.getsize(f)]
    out = subprocess.run([BENCH, "score", os.path.join(HERE, "data", f"{name}.tsv"), *[f for _, f in files]], capture_output=True, text=True, check=True).stdout.splitlines()[1:]
    print(f"\n### {title}\n\n| | Wrong words | Wrong letters | Recordings |\n| --- | ---: | ---: | ---: |")
    for (e, _), row in zip(files, out):
        w, c = re.findall(r"([\d.]+)%", row)
        clips = row.split()[2]
        print(f"| {NAMES[e]} | {float(w):.1f} % | {float(c):.1f} % | {clips} |")
