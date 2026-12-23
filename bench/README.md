# How good is it?

Word error rate: of every 100 words spoken, how many come out wrong, missing or added. Less is better.

![Word error rates](../docs/images/bench-light.svg)

### Persian

| | Wrong words | Wrong letters | Recordings |
| --- | ---: | ---: | ---: |
| **Harf, on this computer** (fast) | 8.4 % | 2.9 % | 100 |
| **Harf, on this computer** (accurate) | 6.1 % | 2.4 % | 100 |
| **Harf with Gemini**, cleanup off | 5.7 % | 2.0 % | 100 |
| **Harf with Gemini** | 5.8 % | 2.1 % | 100 |
| Whisper large-v3-turbo | 23.6 % | 8.1 % | 100 |
| Whisper small | 52.3 % | 17.0 % | 100 |
| Whisper tiny | 91.3 % | 41.3 % | 100 |

### English

| | Wrong words | Wrong letters | Recordings |
| --- | ---: | ---: | ---: |
| **Harf, on this computer** (fast) | 9.6 % | 4.6 % | 100 |
| **Harf, on this computer** (accurate) | 4.5 % | 1.9 % | 100 |
| **Harf with Gemini**, cleanup off | 4.3 % | 2.0 % | 100 |
| **Harf with Gemini** | 4.2 % | 2.0 % | 100 |
| Whisper large-v3-turbo | 5.1 % | 2.4 % | 100 |
| Whisper small | 6.9 % | 3.1 % | 100 |
| Whisper tiny | 14.3 % | 6.3 % | 100 |

### Changing language halfway

| | Wrong words | Wrong letters | Recordings |
| --- | ---: | ---: | ---: |
| **Harf, on this computer** (fast) | 9.5 % | 4.3 % | 60 |
| **Harf, on this computer** (accurate) | 5.7 % | 2.7 % | 60 |
| **Harf with Gemini**, cleanup off | 5.2 % | 2.2 % | 60 |
| **Harf with Gemini** | 4.9 % | 2.0 % | 60 |
| Whisper large-v3-turbo | 54.8 % | 47.4 % | 60 |
| Whisper small | 67.0 % | 53.3 % | 60 |
| Whisper tiny | 89.4 % | 71.0 % | 60 |

### The same, the list Harf was tuned on

| | Wrong words | Wrong letters | Recordings |
| --- | ---: | ---: | ---: |
| **Harf, on this computer** (fast) | 10.1 % | 5.0 % | 60 |
| **Harf, on this computer** (accurate) | 6.0 % | 2.6 % | 60 |
| **Harf with Gemini**, cleanup off | 7.8 % | 4.0 % | 60 |
| **Harf with Gemini** | 7.5 % | 3.7 % | 60 |

### A sentence of the other language in between

| | Wrong words | Wrong letters | Recordings |
| --- | ---: | ---: | ---: |
| **Harf, on this computer** (fast) | 7.2 % | 3.7 % | 40 |
| **Harf, on this computer** (accurate) | 3.6 % | 1.2 % | 40 |
| **Harf with Gemini**, cleanup off | 12.8 % | 11.1 % | 40 |
| **Harf with Gemini** | 12.9 % | 11.1 % | 40 |

## How this was measured

- **Recordings.** The test sets of [FLEURS](https://huggingface.co/datasets/google/fleurs) (Google, CC BY 4.0): people reading sentences from Wikipedia. 100 Persian and 100 English ones, picked by a fixed seed. Nothing was left out for being hard, not even a clip that's nearly silent.
- **Two languages.** Nobody publishes such recordings for Persian, so these are made from the same ones: a Persian and an English recording joined without a pause (60, plus 60 others), and a short sentence of one language between two of the other (40).
- **Harf** ran as it does in the app, with the sound fed in at the speed of talking. It wasn't told which of the two languages it would hear.
- **Whisper** ran through faster-whisper 1.2.1 (int8, beam 5) and *was* told the language on the Persian and English lists. For two languages it had its multilingual mode.
- **Counting.** Before comparing, both texts lose their punctuation and capitals, and letters and digits with two code points become one. A half-space counts as a space. "Wrong letters" ignores spaces altogether, because Persian can write many words joined or apart.
- **Harf (accurate)** uses optional 1.66 GB Cohere Transcribe 2 models (`cohere-transcribe-2.0-Q5_K_M.gguf` and `cohere-transcribe-2.0-persian-Q5_K_M.gguf`) through `transcribe.cpp` / `ggml` with Vulkan GPU acceleration when available, while tinyasr still shows live words and detects language switches.
- **Gemini** was `gemini-transcribe-live-1` (combined with local voting), with `gemini-3.5-flash-lite` for the cleanup, on 23 December 2026 (`switch` and `inserted` Gemini rows remain from the 22 December run). Google may change it.

## What the numbers don't say

- These are read sentences, recorded well. Talking freely in a noisy room is harder for all of them.
- Joined recordings change the speaker along with the language, and that may make the change easier to hear than when one person does it.
- How Harf weighs two languages against each other was tuned on two of these lists. "Changing language halfway" is the list it had never seen, and that's the number we quote.
- FLEURS is public, so any of these models may have seen it in training. tinyasr says it learned *mainly* from [YODAS](https://huggingface.co/datasets/espnet/yodas3). OpenAI and Google don't list their data.
- Gemini's cleanup is there to make a dictation read well: it drops slips and repairs grammar. Against a word-by-word reference some of that counts as errors.
- In English, Whisper small and large make fewer mistakes than Harf's fast 36 MB model, while Harf's optional accurate local model (4.5 %) beats Whisper large-v3-turbo (5.1 %).
- Whisper settles on one language for each stretch of speech. When the language changes inside it, half of what was said is lost or translated, which is what the third table shows.

## How fast is it?

On a laptop from 2020 (AMD Ryzen 9 4900HS, no GPU used), from letting go of the key to the finished text:

| | Persian | English |
| --- | ---: | ---: |
| **Harf, on this computer** | 0.8 s | 0.6 s |
| **Harf with Gemini**, cleanup off | 0.7 s | 0.7 s |
| **Harf with Gemini** | 2.5 s | 2.3 s |
| Whisper tiny | 1.1 s | 0.7 s |
| Whisper small | 6.3 s | 5.4 s |
| Whisper large-v3-turbo | 25 s | 24 s |

The middle one of 10 recordings each (Gemini: of 100), about 15 and 10 seconds long, with nothing else running. The local engines used 4 threads. Harf listens along while you talk, so there's little left to do at the end. Given a whole recording at once, it takes 1.3 and 0.7 seconds.

The app starts and has its models loaded in 0.4 seconds, uses about 110 MB of memory with them, and no processor time while it waits.

## Do it yourself

```sh
cargo build --release -p harf-bench -p harf
target/release/harf models get
python3 bench/prepare.py                       # fetches about 1 GB of speech
GEMINI_API_KEY=… bench/run.sh                  # hours, most of them Whisper's
python3 bench/report.py && python3 bench/chart.py
```

Every transcript behind these numbers is in [results](results).
