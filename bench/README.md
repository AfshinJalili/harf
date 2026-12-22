# How good is it?

Word error rate: of every 100 words spoken, how many come out wrong, missing or added. Less is better.

![Word error rates](../docs/images/bench-light.svg)

TABLES

## How this was measured

- **Recordings.** The test sets of [FLEURS](https://huggingface.co/datasets/google/fleurs) (Google, CC BY 4.0): people reading sentences from Wikipedia. 100 Persian and 100 English ones, picked by a fixed seed. Nothing was left out for being hard, not even a clip that's nearly silent.
- **Two languages.** Nobody publishes such recordings for Persian, so these are made from the same ones: a Persian and an English recording joined without a pause (60, plus 60 others), and a short sentence of one language between two of the other (40).
- **Harf** ran as it does in the app, with the sound fed in at the speed of talking. It wasn't told which of the two languages it would hear.
- **Whisper** ran through faster-whisper 1.2.1 (int8, beam 5) and *was* told the language on the Persian and English lists. For two languages it had its multilingual mode.
- **Counting.** Before comparing, both texts lose their punctuation and capitals, and letters and digits with two code points become one. A half-space counts as a space. "Wrong letters" ignores spaces altogether, because Persian can write many words joined or apart.
- **Gemini** was `gemini-3.5-transcribe-live`, with `gemini-3.5-flash-lite` for the cleanup, on 22 December 2026. Google may change it.

## What the numbers don't say

- These are read sentences, recorded well. Talking freely in a noisy room is harder for all of them.
- Joined recordings change the speaker along with the language, and that may make the change easier to hear than when one person does it.
- How Harf weighs two languages against each other was tuned on two of these lists. "Changing language halfway" is the list it had never seen, and that's the number we quote.
- FLEURS is public. Any of these models may have seen it in training, and their makers don't say.
- Gemini's cleanup is there to make a dictation read well: it drops slips and repairs grammar. Against a word-by-word reference some of that counts as errors.
- In English, WHISPEREN

## How fast is it?

On a laptop from 2020 (AMD Ryzen 9 4900HS, no GPU used), from letting go of the key to the finished text:

SPEED

## Do it yourself

```sh
cargo build --release -p harf-bench -p harf
target/release/harf models get
python3 bench/prepare.py                       # fetches about 1 GB of speech
GEMINI_API_KEY=… bench/run.sh                  # hours, most of them Whisper's
python3 bench/report.py && python3 bench/chart.py
```

Every transcript behind these numbers is in [results](results).
