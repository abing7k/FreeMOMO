#!/usr/bin/env python3
"""Fetch the pinned US and UK LiteRT speech models."""
from hashlib import sha256
from pathlib import Path
from shutil import copyfileobj
from urllib.request import urlopen

ANDROID = Path(__file__).resolve().parents[1]
MODELS = (
    (
        "litert-community/phonon-31m-en",
        "ee374c33f0f6f8ed1d9f761e21cdb97df6accfe8",
        "phonon_int8.litertlm",
        "b33a9a0d65acec36762db38a2bff6d899f4aab34b196bb56d89fab5665eabebe",
    ),
    (
        "litert-community/Kokoro-82M",
        "bdb0c6b9f81ad6622711236de0d1f1188b296fca",
        "kokoro_int8_fp16.litertlm",
        "e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1",
    ),
)
OUTPUT_DIR = ANDROID / ".gradle/phonon-bundle/assets"


def digest_file(path):
    digest = sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def prepare_model(repo, revision, name, expected_digest):
    output = OUTPUT_DIR / name
    if output.is_file() and digest_file(output) == expected_digest:
        return

    partial = output.with_suffix(output.suffix + ".part")
    url = f"https://huggingface.co/{repo}/resolve/{revision}/{name}"
    try:
        print(f"Downloading {name} from LiteRT Community", flush=True)
        with urlopen(url, timeout=120) as source, partial.open("wb") as target:
            copyfileobj(source, target)
        if digest_file(partial) != expected_digest:
            raise ValueError(f"SHA-256 mismatch for {name}")
        partial.replace(output)
    finally:
        partial.unlink(missing_ok=True)


def main():
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    for model in MODELS:
        prepare_model(*model)


if __name__ == "__main__":
    main()
