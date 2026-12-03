#!/usr/bin/env python3
"""Fetch the pinned Kokoro model and Android runtime used by FreeMOMO."""
from hashlib import sha256
from pathlib import Path
from shutil import copyfileobj
import struct
import tarfile
from urllib.request import urlopen

ANDROID = Path(__file__).resolve().parents[1]
CACHE = ANDROID / ".gradle/kokoro-upstream"
BUNDLE = ANDROID / ".gradle/kokoro-bundle"
SHERPA = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
MODEL_NAME = "kokoro-int8-multi-lang-v1_0"
AAR_NAME = "sherpa-onnx-2.0.3.aar"
MODEL_FILES = ("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt", "LICENSE")


def download(name, url, digest):
    CACHE.mkdir(parents=True, exist_ok=True)
    path = CACHE / name
    if path.is_file():
        with path.open("rb") as source:
            if sha256_file(source) == digest:
                return path
    partial = path.with_suffix(path.suffix + ".part")
    try:
        print(f"Downloading {name}", flush=True)
        with urlopen(url, timeout=90) as source, partial.open("wb") as target:
            copyfileobj(source, target)
        with partial.open("rb") as source:
            if sha256_file(source) != digest:
                raise ValueError(f"SHA-256 mismatch for {name}")
        partial.replace(path)
    finally:
        partial.unlink(missing_ok=True)
    return path


def sha256_file(source):
    digest = sha256()
    for chunk in iter(lambda: source.read(1024 * 1024), b""):
        digest.update(chunk)
    return digest.hexdigest()


def main():
    archive_name = f"{MODEL_NAME}.tar.bz2"
    archive = download(archive_name, f"{SHERPA}/tts-models/{archive_name}",
                       "72c347230107ef8a31098ec4d468a605244beef5f1ed00db97efa13518800653")
    runtime = download(AAR_NAME, f"{SHERPA}/v2.0.3/{AAR_NAME}",
                       "4c766e2e74c9d33d595338c21fe3b305c73ba45d47e96a235675c33142a2ec50")
    assets = BUNDLE / "assets/kokoro-v1-int8"
    assets.mkdir(parents=True, exist_ok=True)
    remaining = set(MODEL_FILES)
    with tarfile.open(archive, "r|bz2") as package:
        for entry in package:
            name = entry.name.removeprefix(f"{MODEL_NAME}/")
            if not entry.isfile() or name not in remaining:
                continue
            source = package.extractfile(entry)
            with source, (assets / name).open("wb") as output:
                copyfileobj(source, output)
            remaining.remove(name)
            if not remaining:
                break
    if remaining:
        raise ValueError(f"Missing model files: {sorted(remaining)}")
    # Keep the upstream speaker indices. Zero the unused embeddings so APK
    # compression only stores the two voices that the app can select.
    voices = assets / "voices.bin"
    raw = voices.read_bytes()
    stride = 510 * 256 * 4
    if len(raw) != 54 * stride:
        raise ValueError("Unexpected Kokoro voice layout")
    kept = bytearray(len(raw))
    for speaker in (3, 21):  # af_heart, bf_emma
        offset = speaker * stride
        kept[offset:offset + stride] = raw[offset:offset + stride]
    voices.write_bytes(kept)
    for accent in ("us", "gb"):
        lexicon = assets / f"lexicon-{accent}-en"
        with lexicon.with_suffix(".txt").open(encoding="utf-8") as source:
            keys = {
                struct.unpack(">q", sha256(line.split(maxsplit=1)[0].lower().encode()).digest()[:8])[0]
                for line in source if line.strip()
            }
        lexicon.with_suffix(".idx").write_bytes(struct.pack(f">{len(keys)}q", *sorted(keys)))
    with runtime.open("rb") as source, (BUNDLE / AAR_NAME).open("wb") as output:
        copyfileobj(source, output)


if __name__ == "__main__":
    main()
