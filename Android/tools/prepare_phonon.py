#!/usr/bin/env python3
"""Fetch the pinned Phonon 31M INT8 LiteRT speech model."""
from hashlib import sha256
from pathlib import Path
from shutil import copyfileobj
from urllib.request import urlopen

ANDROID = Path(__file__).resolve().parents[1]
MODEL = "phonon_int8.litertlm"
MODEL_SHA256 = "b33a9a0d65acec36762db38a2bff6d899f4aab34b196bb56d89fab5665eabebe"
MODEL_URL = (
    "https://huggingface.co/litert-community/phonon-31m-en/resolve/"
    "ee374c33f0f6f8ed1d9f761e21cdb97df6accfe8/phonon_int8.litertlm"
)
OUTPUT = ANDROID / ".gradle/phonon-bundle/assets" / MODEL


def digest_file(path):
    digest = sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def main():
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    if OUTPUT.is_file() and digest_file(OUTPUT) == MODEL_SHA256:
        return

    partial = OUTPUT.with_suffix(OUTPUT.suffix + ".part")
    try:
        print(f"Downloading {MODEL} from LiteRT Community", flush=True)
        with urlopen(MODEL_URL, timeout=120) as source, partial.open("wb") as target:
            copyfileobj(source, target)
        if digest_file(partial) != MODEL_SHA256:
            raise ValueError(f"SHA-256 mismatch for {MODEL}")
        partial.replace(OUTPUT)
    finally:
        partial.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
