#!/usr/bin/env python3
"""Original pneumatic release synthesis. Requires ffmpeg only to regenerate the checked-in Ogg.

Pass --ffmpeg PATH to use an ffmpeg that is not on the PATH."""
import math
import random
import sys
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

import numpy as np
from scipy import signal

ROOT = Path(__file__).resolve().parents[1]
RATE = 44100
FFMPEG = 'ffmpeg'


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


# Release valve whistle of a modern commuter EMU, measured from a recording the owner supplied (E131-500): the exhaust
# rings as one narrow band (about 50 Hz wide) that holds near 3.1 kHz, then falls with the cylinder pressure to about
# 0.8 kHz over three seconds, with a faint second harmonic. Seconds after the valve opens, Hz.
WHISTLE = [(0, 1800), (.06, 2600), (.12, 3000), (.25, 3100), (.62, 2990), (.9, 2840), (1.18, 2690), (1.46, 2480), (1.74, 2240),
           (2.02, 2000), (2.3, 1800), (2.57, 1510), (2.85, 1250), (3.13, 1035), (3.41, 840), (3.6, 760)]
# Level, dB under the loudest part: a fast swell, a steady second, a brief re-swell and a long fall.
LEVEL = [(0, -30), (.04, -6), (.12, -1), (.85, 0), (1.0, -5), (1.3, -6), (1.4, -2), (1.55, -6), (1.75, -11), (2.5, -15),
         (3.1, -20), (3.5, -28), (3.7, -60)]


def whistle_release_pcm():
    rng = np.random.default_rng(1802)
    n = round(RATE * 3.7)
    t = np.arange(n) / RATE

    def curve(points):
        return np.interp(t, [p[0] for p in points], [p[1] for p in points])

    def slow(cut, size=1.0):
        x = signal.sosfiltfilt(signal.butter(2, cut, 'lowpass', fs=RATE, output='sos'), rng.standard_normal(n))
        return x / np.std(x) * size
    # Narrow band: the pitch wanders some 30 Hz around the glide, and the strength flutters by about 2 dB.
    frequency = curve(WHISTLE) + slow(30, 30)
    level = 10 ** ((curve(LEVEL) + slow(8, 1.5)) / 20)
    phase = 2 * np.pi * np.cumsum(frequency) / RATE
    whistle = (np.sin(phase) + .12 * np.sin(2 * phase + 1) + .04 * np.sin(3 * phase + 2)) * level
    # Turbulent air under the whistle, about 14 dB down, centred on 1-3 kHz.
    rush = signal.sosfilt(signal.butter(2, [800, 4000], 'bandpass', fs=RATE, output='sos'), rng.standard_normal(n))
    rush = rush / np.std(rush) * level * 10 ** (-14 / 20)
    # The valve opening: a short broadband puff.
    puff = signal.sosfilt(signal.butter(2, [400, 6000], 'bandpass', fs=RATE, output='sos'), rng.standard_normal(n))
    puff = puff / np.std(puff) * np.exp(-t / .03) * (1 - np.exp(-t / .002)) * .35
    x = whistle + rush + puff
    x = x / np.max(np.abs(x)) * .85
    return (np.clip(x, -1, 1) * 32767).astype('<i2').tobytes()


def write(name, pcm):
    target = ROOT / f'src/main/resources/assets/create_train_controlling_systems/sounds/train/{name}.ogg'
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / 'release.wav'
        with wave.open(str(wav), 'wb') as sound:
            sound.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
            sound.writeframes(pcm)
        subprocess.run([FFMPEG, '-hide_banner', '-loglevel', 'error', '-y', '-i', str(wav),
                        '-map_metadata', '-1', '-c:a', 'libvorbis', '-q:a', '5', str(target)], check=True)
    print(target.relative_to(ROOT))


def generate():
    write('brake_release', release_pcm())
    write('brake_release_whistle', whistle_release_pcm())


if __name__ == '__main__':
    if '--ffmpeg' in sys.argv:
        FFMPEG = sys.argv[sys.argv.index('--ffmpeg') + 1]
    generate()
