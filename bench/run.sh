#!/usr/bin/env bash
# Every engine over every list. Goes on where it stopped. Needs the local models (harf models get)
# and, for Gemini, GEMINI_API_KEY.
set -euo pipefail
cd "$(dirname "$0")"
bench=${BENCH:-../target/release/harf-bench}
mkdir -p results
for list in ${LISTS:-fa en switch inserted fresh}; do
  for engine in ${ENGINES:-local local-file gemini-raw gemini}; do
    "$bench" run "data/$list.tsv" "$engine" "results/$list.$engine.jsonl" fa,en
  done
  # Whisper is told the language where there is one; Harf has to hear which of the two it is.
  case $list in fa|en) told=$list ;; *) told= ;; esac
  for model in ${WHISPER-tiny small large-v3-turbo}; do
    uv run -q --with faster-whisper==1.2.1 --with 'av<18' python whisper.py "data/$list.tsv" "$model" "results/$list.whisper-$model.jsonl" $told
  done
done
