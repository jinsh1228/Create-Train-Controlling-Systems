#!/usr/bin/env python3
"""Original pneumatic release synthesis. Requires ffmpeg only to regenerate the checked-in Ogg."""
import math
import random
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RATE = 44100


def release_pcm():
    rng = random.Random(1801)
    low = body = air = previous = high = 0.0
    frames = bytearray()
    for index in range(round(RATE * 1.35)):
        t = index / RATE
        noise = rng.uniform(-1, 1)
        low += .035 * (noise - low)
        body += .16 * (noise - body)
        air += .62 * (noise - air)
        high = .94 * (high + air - previous)
        previous = air
        opening = 1 - math.exp(-t / .014)
        tail = math.exp(-t / .30) * min(1, (1.35 - t) / .10)
        # Valve opening followed by turbulent exhaust; no steam rhythm or copied recordings.
        hiss = (high * .65 + (body - low) * 1.2) * opening * tail
        valve = math.sin(2 * math.pi * 460 * t) * math.exp(-t / .009) * .16
        sample = math.tanh((hiss + valve) * 1.8) * .82
        frames.extend(struct.pack('<h', round(sample * 32767)))
    return bytes(frames)


def generate():
    target = ROOT / 'src/main/resources/assets/create_train_controlling_systems/sounds/train/brake_release.ogg'
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / 'release.wav'
        with wave.open(str(wav), 'wb') as sound:
            sound.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
            sound.writeframes(release_pcm())
        subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-i', str(wav),
                        '-map_metadata', '-1', '-c:a', 'libvorbis', '-q:a', '5', str(target)], check=True)
    print(target.relative_to(ROOT))


if __name__ == '__main__':
    generate()
