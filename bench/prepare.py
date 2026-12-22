#!/usr/bin/env python3
"""Fetches real recorded speech and writes the lists harf-bench reads.

Speech: the test sets of FLEURS (Google, CC BY 4.0), people reading Wikipedia sentences.
data/fa.tsv, data/en.tsv    100 Persian and 100 English sentences, picked by a fixed seed
data/switch.tsv             60 recordings that change language halfway, without a pause
data/fresh.tsv              60 more of those, from sentences in none of the other lists. How Harf weighs the two
                            languages was chosen on switch and inserted; these it had never seen
data/inserted.tsv           40 recordings with a short sentence of the other language in the middle

Nothing is left out for being hard: whole sentences, every speaker, also the very quiet ones."""
import array, csv, os, random, struct, tarfile, urllib.request, wave

HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")
SPEECH = os.environ.get("FLEURS", os.path.join(DATA, "fleurs"))
URL = "https://huggingface.co/datasets/google/fleurs/resolve/main/data"
RATE = 16000


def fetch(lang):
    folder = os.path.join(SPEECH, lang)
    if not os.path.isdir(os.path.join(folder, "test")):
        os.makedirs(folder, exist_ok=True)
        urllib.request.urlretrieve(f"{URL}/{lang}/test.tsv", os.path.join(folder, "test.tsv"))
        with urllib.request.urlopen(f"{URL}/{lang}/audio/test.tar.gz") as r, tarfile.open(fileobj=r, mode="r|gz") as t:
            t.extractall(folder, filter="data")
    return folder


def read(path):
    b, i, fmt = open(path, "rb").read(), 12, None
    while i + 8 <= len(b):
        n = struct.unpack("<I", b[i + 4:i + 8])[0]
        if b[i:i + 4] == b"fmt ":
            fmt = struct.unpack("<HHIIHH", b[i + 8:i + 24])
        if b[i:i + 4] == b"data":
            a = array.array("f" if fmt[0] == 3 else "h")
            d = b[i + 8:i + 8 + n]
            a.frombytes(d[:len(d) // a.itemsize * a.itemsize])
            return [x if fmt[0] == 3 else x / 32768 for x in a]
        i += 8 + n + (n & 1)


def trimmed(s, pad=RATE // 10):
    """Without the silence around it, at an even loudness."""
    peak = max(map(abs, s))
    loud = [i for i in range(0, len(s) - 80, 80) if max(map(abs, s[i:i + 80])) > peak * 0.05]
    return [x * 0.4 / peak for x in s[max(0, loud[0] - pad):loud[-1] + pad]]


def write(path, samples):
    with wave.open(path, "wb") as w:
        w.setnchannels(1), w.setsampwidth(2), w.setframerate(RATE)
        w.writeframes(array.array("h", [int(max(-1, min(1, v)) * 32767) for v in samples]).tobytes())


def tsv(name, rows):
    open(os.path.join(DATA, name), "w", encoding="utf-8").write("".join("\t".join(r) + "\n" for r in rows))
    print(f"{name}: {len(rows)}")


random.seed(7)
os.makedirs(DATA, exist_ok=True)
rows = {}
for code, lang in (("fa", "fa_ir"), ("en", "en_us")):
    folder, seen, all_ = fetch(lang), set(), []
    for r in csv.reader(open(os.path.join(folder, "test.tsv"), encoding="utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE):
        if r[0] not in seen:  # one speaker for each sentence
            seen.add(r[0])
            all_.append((f"{code}-{r[0]}", os.path.join(folder, "test", r[1]), code, r[2].replace("\t", " ")))
    random.shuffle(all_)
    rows[code] = all_
    tsv(f"{code}.tsv", all_[:100])



def switches(name, first):
    out = []
    os.makedirs(os.path.join(DATA, name), exist_ok=True)
    for k in range(60):
        a, b = rows["fa"][first + k], rows["en"][first + k]
        if k % 2 == 0:
            a, b = b, a
        path = os.path.join(DATA, name, f"{k}.wav")
        write(path, trimmed(read(a[1])) + trimmed(read(b[1])))
        out.append((f"{name}-{k}", path, "fa+en", f"{a[3]} {b[3]}"))
    tsv(f"{name}.tsv", out)


switches("switch", 0)

short = {}
for code, all_ in rows.items():
    clips = [(trimmed(read(r[1])), r[3]) for r in sorted(all_, key=lambda r: os.path.getsize(r[1]))[:24]]
    short[code] = sorted(clips, key=lambda c: len(c[0]))[:20]
out = []
os.makedirs(os.path.join(DATA, "inserted"), exist_ok=True)
for k in range(40):
    outer, inner = ("fa", "en") if k % 2 else ("en", "fa")
    x, y, z = short[outer][k // 2], short[inner][k // 2], short[outer][(k // 2 + 7) % 20]
    pause = [0.0] * int(RATE * (0.25 + 0.05 * (k % 5)))
    path = os.path.join(DATA, "inserted", f"{k}.wav")
    write(path, x[0] + pause + y[0] + pause + z[0])
    out.append((f"inserted-{k}", path, "fa+en", f"{x[1]} {y[1]} {z[1]}"))
tsv("inserted.tsv", out)

used = {r[3] for code in rows for r in rows[code][:100]} | {text for clips in short.values() for _, text in clips}
rows = {code: [r for r in all_ if r[3] not in used] for code, all_ in rows.items()}
switches("fresh", 0)
