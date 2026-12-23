#!/usr/bin/env python3
"""Writes crates/harf-core/src/catalog.rs from tinyasr's model files.

usage: catalog.py <folder with the *.gz files> <tinyasr commit> <hugging face commit>

The files are read, not trusted: their SHA-256 ends up in Harf, which checks every download."""
import hashlib, json, os, sys, urllib.request

folder, commit, mirror = sys.argv[1:4]
names = sorted(n for n in os.listdir(folder) if n.endswith(".gz"))
sha = {n: hashlib.sha256(open(os.path.join(folder, n), "rb").read()).hexdigest() for n in names}
tree = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/TelegramMessenger/TinyASR/tree/{mirror}/models"))
there = {f["path"].removeprefix("models/"): f.get("lfs", {}).get("oid") for f in tree}

# Shown and preferred in this order; the rest follow by name.
first = ["en-ru-uk", "en-fa", "fa", "en-es-it-pt", "fr-de", "ar", "tr-az", "hi-mr-ur", "zh", "ja", "ko", "pl-cs-sk", "nl-sv-no-da-is-af", "id-ms", "vi"]
ids = [n.removesuffix(".tzf.gz") for n in names if n.endswith(".tzf.gz")]
ids = first + [i for i in ids if i not in first]


def model(ident, file, langs):
    gz = file + ".gz"
    quoted = ", ".join(f'"{l}"' for l in langs)
    size = os.path.getsize(os.path.join(folder, gz))
    return (f'Model {{ id: "{ident}", file: "{file}", langs: &[{quoted}], size: {size}, '
            f'mirrored: {str(there.get(gz) == sha[gz]).lower()}, sha256: "{sha[gz]}", url: "" }}')


rows = "".join(f"    {model(i, i + '.tzf', i.split('-'))},\n" for i in ids)
print(f'''// Written by packaging/catalog.py from the files themselves; don't edit by hand.

const HOME: &str = "https://raw.githubusercontent.com/dkaraush/tinyasr/{commit}/models/";
/// Has the same bytes, for the models marked `mirrored`.
const MIRROR: &str = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/{mirror}/models/";

/// Hears whether someone is talking.
pub const VAD: Model = {model("voice", "silero_vad.onnx", [])};
/// Hears which language it is.
pub const LID: Model = {model("languages", "tinylid.bin", [])};

pub const ALL: &[Model] = &[
{rows}];''')
