#!/usr/bin/env python3
"""Prepare the exact Kokoro checkpoint from the official Sherpa Android engine."""
from hashlib import sha256
from pathlib import Path
from shutil import copyfileobj
from urllib.request import urlopen
from zipfile import ZipFile

ANDROID = Path(__file__).resolve().parents[1]
BUNDLE = ANDROID / ".gradle/sherpa-v202"
ENGINE_APK = "sherpa-onnx-2.0.2-arm64-v8a-eng-tts-engine-kokoro-int8-multi-lang-v1_1.apk"
SHERPA_AAR = "sherpa-onnx-2.0.2.aar"
PIPER_AAR = "piper-phonemize-1.5.9.aar"
MODEL_DIR = "kokoro-int8-multi-lang-v1_1"
MODEL_FILES = ("model.int8.onnx", "voices.bin", "tokens.txt", "LICENSE")


def digest_file(path):
    digest = sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def prepare_download(name, url, expected_digest):
    output = BUNDLE / name
    if output.is_file() and digest_file(output) == expected_digest:
        return output

    partial = output.with_suffix(output.suffix + ".part")
    try:
        print(f"Downloading {name}", flush=True)
        with urlopen(url, timeout=120) as source, partial.open("wb") as target:
            copyfileobj(source, target)
        if digest_file(partial) != expected_digest:
            raise ValueError(f"SHA-256 mismatch for {name}")
        partial.replace(output)
    finally:
        partial.unlink(missing_ok=True)
    return output


def main():
    BUNDLE.mkdir(parents=True, exist_ok=True)
    apk = prepare_download(
        ENGINE_APK,
        "https://huggingface.co/csukuangfj2/sherpa-onnx-apk/resolve/main/tts-engine-new/2.0.2/" + ENGINE_APK,
        "ec9f0744245929f0c7c1629241f006f4f0febb5c2423a60587afa2e33072a7d8",
    )
    prepare_download(
        SHERPA_AAR,
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.2/" + SHERPA_AAR,
        "6420cfb86c2ef8462dadd77b2202b7430487bdfb2bc715e9ce2864871209a80e",
    )
    prepare_download(
        PIPER_AAR,
        "https://github.com/csukuangfj/piper-phonemize/releases/download/v1.5.9/" + PIPER_AAR,
        "d0ed1cc8ac8029937a10099539ff4e532e4ec875a4745137283b618d9075daa2",
    )
    with ZipFile(apk) as archive:
        for name in MODEL_FILES:
            archive.extract(f"assets/{MODEL_DIR}/{name}", BUNDLE)


if __name__ == "__main__":
    main()
