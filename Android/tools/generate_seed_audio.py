"""Generate bundled seed pronunciations from the FreeMOMO wordbook text.

Requires eSpeak NG and FFmpeg. All synthesis runs locally.
"""

from concurrent.futures import ThreadPoolExecutor
from hashlib import sha256
import json
from pathlib import Path
import subprocess


ANDROID = Path(__file__).resolve().parent.parent
SEEDS = ANDROID / "data/src/main/assets/seed_wordbooks"
OUTPUT = ANDROID / "core/src/main/assets/pronunciation"
SAMPLE = "Hello. Listen and repeat. This is a pronunciation test."
VOICES = {"us": "en-us", "uk": "en-gb"}


def generate(job):
    accent, phrase = job
    destination = OUTPUT / accent / (sha256(phrase.encode()).hexdigest() + ".mp3")
    if destination.is_file():
        return
    wave = subprocess.check_output(["espeak-ng", "-v", VOICES[accent], "--stdout", phrase])
    subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-f", "wav", "-i", "-", "-codec:a", "libmp3lame",
         "-b:a", "48k", "-y", str(destination)],
        input=wave,
        check=True,
    )


def main():
    phrases = {SAMPLE}
    for name in json.loads((SEEDS / "index.json").read_text())["files"]:
        for entry in json.loads((SEEDS / name).read_text())["words"]:
            phrases.add(entry["word"].strip())
            phrases.update(example["english"].strip() for example in entry.get("examples", []))
    phrases.discard("")
    for accent in VOICES:
        (OUTPUT / accent).mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(max_workers=6) as executor:
        list(executor.map(generate, ((accent, phrase) for accent in VOICES for phrase in sorted(phrases))))
    print(f"Generated {len(phrases)} phrases per accent")


if __name__ == "__main__":
    main()
