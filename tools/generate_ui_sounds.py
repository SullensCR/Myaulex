#!/usr/bin/env python3
"""Deterministically synthesize the original Myau UI sound effects."""

import math
import random
import struct
import subprocess
import tempfile
import wave
from pathlib import Path


RATE = 22_050
PEAK = 0.24
OUTPUT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/myau/sounds/ui"


def render(name, duration, tones, noise=0.0, seed=0):
    count = round(RATE * duration)
    rng = random.Random(seed)
    values = []
    for index in range(count):
        t = index / RATE
        progress = index / max(1, count - 1)
        envelope = min(1.0, index / max(1, round(RATE * 0.004))) * (1.0 - progress) ** 2
        tone = sum(amplitude * math.sin(2.0 * math.pi * frequency * t) for frequency, amplitude in tones)
        sample = (tone + noise * (rng.random() * 2.0 - 1.0)) * envelope
        values.append(sample)

    peak = max((abs(value) for value in values), default=1.0)
    scale = min(1.0, PEAK / peak) if peak else 1.0
    pcm = b"".join(struct.pack("<h", round(value * scale * 32767)) for value in values)

    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="myau-ui-sound-") as temp:
        wav_path = Path(temp) / f"{name}.wav"
        with wave.open(str(wav_path), "wb") as wav_file:
            wav_file.setnchannels(1)
            wav_file.setsampwidth(2)
            wav_file.setframerate(RATE)
            wav_file.writeframes(pcm)
        subprocess.run([
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", str(wav_path),
            "-map_metadata", "-1", "-c:a", "libvorbis", "-q:a", "3", str(OUTPUT / f"{name}.ogg"),
        ], check=True)


if __name__ == "__main__":
    render("tap", 0.075, [(1780, 0.72), (2670, 0.18)], noise=0.08, seed=1701)
    render("toggle", 0.125, [(620, 0.65), (930, 0.28), (1240, 0.12)])
    render("panel", 0.180, [(480, 0.62), (720, 0.24), (960, 0.08)])
