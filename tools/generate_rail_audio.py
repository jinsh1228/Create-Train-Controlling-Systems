#!/usr/bin/env python3
"""Original rail joint, turnout and rolling sounds for heavy cars. No recordings are used.

Requires numpy, scipy and ffmpeg (with Vorbis) only to regenerate the checked-in Ogg files.
Pass --demo OUT.wav to also write a pass-by of a 4-car train at 70 km/h over joints and a turnout.
"""
import subprocess
import sys
import tempfile
import wave
from pathlib import Path

import numpy as np
from scipy import signal

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'src/main/resources/assets/create_train_controlling_systems/sounds/train/rail'
RATE = 44100
FFMPEG = 'ffmpeg'


def band(x, low, high, order=2):
    sos = signal.butter(order, [low, high], 'bandpass', fs=RATE, output='sos')
    return signal.sosfilt(sos, x)


def lowpass(x, cut, order=2):
    return signal.sosfilt(signal.butter(order, cut, 'lowpass', fs=RATE, output='sos'), x)


def metal(t, rng, low, high, count, decay, tilt):
    """Inharmonic steel modes of the rail end and wheel tyre. Unrelated frequencies, with no pitch drop, are what make a
    strike sound like steel rather than a drum."""
    out = np.zeros_like(t)
    for f in np.exp(rng.uniform(np.log(low), np.log(high), count)):
        d = decay * (1000 / f) ** .5 * rng.uniform(.6, 1.4)
        level = (f / 1000) ** tilt * rng.uniform(.4, 1)
        # Close pairs beat against each other like a real steel part.
        for detune in (1, 1.003 + rng.uniform(0, .005)):
            out += level * np.sin(2 * np.pi * f * detune * t + rng.uniform(0, 2 * np.pi)) * np.exp(-t / d)
    return out / np.max(np.abs(out))


def clack(rng, length, ring=.6, ring_decay=.045, knock=.4, rattle=0.0, gap=None):
    """The wheel leaves the rail end with a light tick and lands on the next rail a few milliseconds later."""
    t = np.arange(round(RATE * length)) / RATE
    noise = rng.standard_normal(t.size)
    gap = rng.uniform(.004, .008) if gap is None else gap
    late = np.maximum(t - gap, 0)
    after = t >= gap
    excite = .3 * np.exp(-t / .0007) + after * np.exp(-late / .0011)
    crack = band(noise, 1500, 7000) * excite
    steel = np.zeros_like(t)
    steel[after] = metal(late[after], rng, 550, 5500, 28, ring_decay, .2)
    steel *= 1 - np.exp(-late / .0004)
    # Sleepers and ballast: a short dull knock from noise, never a tone.
    body = band(noise, 90, 420) * after * np.exp(-late / .016)
    out = crack * .9 + steel * ring + body / np.max(np.abs(body)) * knock
    if rattle:
        # Switch and check rails chattering: irregular steel bursts after the hit.
        bursts = np.zeros_like(t)
        for _ in range(int(10 * rattle) + 3):
            at = gap + rng.uniform(.01, .12)
            bursts += (t >= at) * np.exp(-np.maximum(t - at, 0) / .004) * rng.uniform(.2, .6)
        out += band(noise, 1000, 5000) * bursts * rattle
    return out * np.minimum(1, (length - t) / .03)


def joint(seed):
    rng = np.random.default_rng(seed)
    return clack(rng, .4, ring=rng.uniform(.5, .7), ring_decay=.045, knock=rng.uniform(.35, .5))


def frog(seed):
    rng = np.random.default_rng(seed)
    return clack(rng, .55, ring=.85, ring_decay=.07, knock=.55, rattle=.35, gap=.003)


def switch(seed):
    """Wheel over the switch rail tip, then the heel joint a moment later, with the rails chattering."""
    rng = np.random.default_rng(seed)
    first = clack(rng, .6, ring=.8, ring_decay=.06, knock=.5, rattle=.6)
    second = clack(rng, .45, ring=.6, ring_decay=.045, knock=.4)
    gap = round(RATE * rng.uniform(.045, .07))
    x = np.zeros(first.size + gap)
    x[:first.size] += first
    x[gap:gap + second.size] += .7 * second
    return x


def loop(seed, seconds, shape):
    """Seamless rolling noise: wheel and rail roughness filtered by the car and the track."""
    rng = np.random.default_rng(seed)
    n = round(RATE * seconds)
    fade = round(RATE * .4)
    x = shape(rng.standard_normal(n + fade), rng)
    head, tail = x[:fade], x[n:n + fade]
    w = np.linspace(0, 1, fade)
    out = x[:n].copy()
    out[:fade] = head * np.sqrt(w) + tail * np.sqrt(1 - w)
    return out


def rolling_shape(noise, rng):
    t = np.arange(noise.size) / RATE
    rumble = lowpass(noise, 140, 4) * 2.2
    roll = band(noise, 160, 700) * 1.4
    rough = band(noise, 700, 2200) * .35
    # Slow swell from wheel out-of-roundness and sleeper spacing, so the loop is not flat.
    swell = 1 + .18 * np.sin(2 * np.pi * 1.3 * t + rng.uniform(0, 6)) + .1 * np.sin(2 * np.pi * 3.7 * t)
    return (rumble + roll + rough) * swell


def inside_shape(noise, rng):
    t = np.arange(noise.size) / RATE
    boom = lowpass(noise, 110, 4) * 2.6
    body = band(noise, 110, 420) * 1.5
    swell = 1 + .2 * np.sin(2 * np.pi * .9 * t + rng.uniform(0, 6))
    return (boom + body) * swell


def roar_shape(noise, rng):
    t = np.arange(noise.size) / RATE
    roar = band(noise, 400, 1800) * 1.0 + band(noise, 1800, 4200) * .3 + lowpass(noise, 200) * 1.2
    swell = 1 + .15 * np.sin(2 * np.pi * 2.1 * t + rng.uniform(0, 6))
    return roar * swell


def normalize(x, peak=.89):
    x = np.tanh(x / np.max(np.abs(x)) * 1.3)
    return x / np.max(np.abs(x)) * peak


def write_wav(path, x):
    pcm = (np.clip(x, -1, 1) * 32767).astype('<i2')
    with wave.open(str(path), 'wb') as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(RATE)
        out.writeframes(pcm.tobytes())


def write_ogg(name, x):
    OUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        wav = Path(tmp) / 'a.wav'
        write_wav(wav, x)
        subprocess.run([FFMPEG, '-hide_banner', '-loglevel', 'error', '-y', '-i', str(wav), '-c:a', 'libvorbis',
                        '-q:a', '4', '-ac', '1', str(OUT / f'{name}.ogg')], check=True)


def sounds():
    out = {}
    for i in range(4):
        out[f'joint_{i + 1}'] = normalize(joint(2501 + i))
    for i in range(3):
        out[f'switch_{i + 1}'] = normalize(switch(3301 + i))
    for i in range(2):
        out[f'frog_{i + 1}'] = normalize(frog(4101 + i))
    out['rolling'] = normalize(loop(5101, 6, rolling_shape), .7)
    out['rolling_inside'] = normalize(loop(5201, 6, inside_shape), .7)
    out['roar'] = normalize(loop(5301, 5, roar_shape), .6)
    return out


def demo(s, path):
    """A 4-car train (20 m cars, bogie centres 14 m apart, 2.1 m wheelbase) at 70 km/h."""
    speed = 70 / 3.6
    seconds = 9.0
    x = np.zeros(round(RATE * seconds))
    roll = np.tile(s['rolling'], 3)[:x.size] * .35 + np.tile(s['roar'], 3)[:x.size] * .12
    x += roll
    axles = []
    for car in range(4):
        for bogie in (3, 17):
            for axle in (0, 2.1):
                axles.append(car * 20 + bogie + axle)
    joints = [10 + 25 * k for k in range(8)]
    rng = np.random.default_rng(7)
    for j in joints:
        for a in axles:
            t = (j + a) / speed
            if t < seconds - .8:
                hit = s[f'joint_{rng.integers(1, 5)}'] * .8
                i = round(t * RATE)
                x[i:i + hit.size] += hit[:x.size - i]
    for a in axles:
        t = (95 + a) / speed
        if t < seconds - .8:
            for name, offset in ((f'switch_{rng.integers(1, 4)}', 0), (f'frog_{rng.integers(1, 3)}', 7 / speed)):
                hit = s[name] * .9
                i = round((t + offset) * RATE)
                x[i:i + hit.size] += hit[:x.size - i]
    write_wav(path, x / np.max(np.abs(x)) * .9)


def main():
    global FFMPEG
    args = sys.argv[1:]
    if '--ffmpeg' in args:
        FFMPEG = args[args.index('--ffmpeg') + 1]
    s = sounds()
    for name, x in s.items():
        write_ogg(name, x)
    if '--demo' in args:
        demo(s, args[args.index('--demo') + 1])


if __name__ == '__main__':
    main()
