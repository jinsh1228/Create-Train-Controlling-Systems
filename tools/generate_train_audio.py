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


# Release of a modern commuter EMU, measured from a recording the owner supplied (E131-500): a loud air rush with a
# whistle riding on it that holds near 3.1 kHz, then falls with the cylinder pressure to about 0.8 kHz over three
# seconds. Seconds after the valve opens, Hz.
WHISTLE = [(0, 1800), (.06, 2600), (.12, 3000), (.25, 3100), (.62, 2990), (.9, 2840), (1.18, 2690), (1.46, 2480),
           (1.74, 2240), (2.02, 2000), (2.3, 1800), (2.57, 1510), (2.85, 1250), (3.13, 1035), (3.41, 840), (3.6, 760)]
# Whistle level, dB under its loudest: a fast swell, a steady second, a brief re-swell and a long fall.
LEVEL = [(0, -30), (.04, -6), (.12, -1), (.85, 0), (1.0, -5), (1.3, -6), (1.4, -2), (1.55, -6), (1.75, -11), (2.5, -15),
         (3.1, -20), (3.5, -28), (3.7, -60)]
# The air rush, dB against the whistle's loudest: it bursts out as the valve opens and empties a little faster.
RUSH = [(0, -40), (.015, 3), (.12, 2), (.5, 0), (1.0, -3), (1.75, -9), (2.5, -15), (3.1, -21), (3.5, -30), (3.7, -60)]
# Spectrum of the rush (Hz, dB): broad turbulent air, strongest at 1.5-7 kHz.
RUSH_SPECTRUM = [(0, -40), (200, -24), (500, -12), (1000, -6), (2000, -2), (3500, 0), (6000, -1), (9000, -6),
                 (13000, -15), (22050, -35)]


def whistle_release_pcm():
    """Shaped noise only, no oscillators: white noise is filtered frame by frame (short-time Fourier transform) to
    the whistle band and the rush spectrum, so both keep the rough texture of real air."""
    rng = np.random.default_rng(1802)
    n = round(RATE * 3.7)
    size, hop = 2048, 256
    f, frames, spectrum = signal.stft(rng.standard_normal(n), RATE, nperseg=size, noverlap=size - hop)

    def at(points, x):
        return np.interp(x, [p[0] for p in points], [p[1] for p in points])

    def unit(shape):
        return shape / np.sqrt(np.sum(shape ** 2, axis=0, keepdims=True) + 1e-20)
    centre = at(WHISTLE, frames)[None, :]
    # The whistle is a band of air about 150 Hz wide with a wider skirt, not a tone; a weaker band sits at twice it.
    band = (np.exp(-.5 * ((f[:, None] - centre) / 65) ** 2) + .3 * np.exp(-.5 * ((f[:, None] - centre) / 260) ** 2)
            + .2 * np.exp(-.5 * ((f[:, None] - 2 * centre) / 130) ** 2))
    whistle = unit(band) * 10 ** (at(LEVEL, frames) / 20)[None, :]
    rush = unit(np.repeat(10 ** (at(RUSH_SPECTRUM, f) / 20)[:, None], frames.size, axis=1)) * 10 ** (at(RUSH, frames) / 20)[None, :]
    _, x = signal.istft(spectrum * (whistle + rush) * np.sqrt(size), RATE, nperseg=size, noverlap=size - hop)
    x = x[:n]
    t = np.arange(n) / RATE
    # Turbulence: the rush flutters by a few dB at 10-30 Hz.
    flutter = signal.sosfiltfilt(signal.butter(2, 30, 'lowpass', fs=RATE, output='sos'), rng.standard_normal(n))
    x = x * 10 ** (flutter / np.std(flutter) * 2.5 / 20)
    # The valve opening: a short, low puff ("pu-") before the rush.
    puff = signal.sosfilt(signal.butter(2, [250, 2500], 'bandpass', fs=RATE, output='sos'), rng.standard_normal(n))
    x = x + puff / np.std(puff) * np.exp(-t / .035) * (1 - np.exp(-t / .003)) * np.std(x[:RATE // 2]) * 2
    x = x / np.max(np.abs(x)) * .89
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
