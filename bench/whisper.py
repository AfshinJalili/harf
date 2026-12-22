#!/usr/bin/env python3
"""The same recordings through Whisper, on the CPU with faster-whisper (int8).

uv run --with faster-whisper==1.2.1 --with 'av<18' python whisper.py <clips.tsv> <model> <out.jsonl> [language]"""
import json, os, sys, time
from faster_whisper import WhisperModel

clips, name, out = sys.argv[1:4]
language = sys.argv[4] if len(sys.argv) > 4 else None
model = WhisperModel(name, device="cpu", compute_type="int8", cpu_threads=4)
done = {json.loads(l)["id"] for l in open(out, encoding="utf-8")} if os.path.exists(out) else set()
with open(out, "a", encoding="utf-8") as f:
    for line in open(clips, encoding="utf-8"):
        ident, wav, _, _ = line.rstrip("\n").split("\t")
        if ident in done:
            continue
        t = time.time()
        segments, info = model.transcribe(wav, language=language, beam_size=5, multilingual=language is None)
        text = " ".join(s.text.strip() for s in segments)
        f.write(json.dumps({"id": ident, "text": text, "lang": info.language, "ms": int((time.time() - t) * 1000), "secs": info.duration}, ensure_ascii=False) + "\n")
        f.flush()
