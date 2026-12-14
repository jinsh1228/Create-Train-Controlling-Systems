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


def response(rng, length, table, reflection=.25):
    """Noise-based impulse response of wheel, rail and sleepers: each band is decaying noise, never a tone. Real
    joint strikes show no narrow spectral peaks; summed sine modes are what made earlier versions sound like a drum."""
    t = np.arange(round(RATE * length)) / RATE
    ir = np.zeros_like(t)
    for low, high, decay, level in table:
        d = decay * rng.uniform(.8, 1.25)
        ir += band(rng.standard_normal(t.size), low, high) * np.exp(-t / d) * level
    # Ground reflection a few milliseconds later, duller than the direct sound.
    lag = round(RATE * rng.uniform(.0025, .0045))
    ir[lag:] += lowpass(ir, 6000)[:-lag] * reflection
    return ir


def contact(rng, gap, landing=1.0, bounces=1):
    """Wheel-rail contact force: a light tick as the wheel leaves the rail end, the landing on the next rail
    (a Hertzian half-sine of a few tenths of a millisecond) and small bounces after it."""
    force = np.zeros(round(RATE * (gap + .02)))
    def pulse(at, width, amp):
        n = max(2, round(RATE * width))
        i = round(RATE * at)
        force[i:i + n] += amp * np.sin(np.pi * np.arange(n) / n)
    pulse(0, rng.uniform(.00005, .0001), .3)
    pulse(gap, rng.uniform(.00008, .00016), landing)
    for k in range(bounces):
        pulse(gap + rng.uniform(.001, .003) * (k + 1), .0001, landing * rng.uniform(.15, .3))
    return force


# (low Hz, high Hz, decay s, level): rail ring lives in 2.5-5 kHz, as noise.
JOINT = [(60, 150, .020, .5), (150, 400, .018, .75), (400, 1000, .016, .55), (1000, 2500, .022, .7),
         (2500, 3600, .055, 1.4), (3600, 5000, .045, 1.0), (5000, 10000, .025, .4), (10000, 15000, .010, .15)]
FROG = [(60, 150, .024, .55), (150, 400, .022, .8), (400, 1000, .020, .6), (1000, 2500, .030, .75),
        (2500, 3600, .075, 1.4), (3600, 5000, .060, 1.05), (5000, 10000, .035, .45), (10000, 15000, .014, .2)]


def strike(rng, table, length, gap, landing=1.0, bounces=1, body=.4):
    hit = signal.fftconvolve(contact(rng, gap, landing, bounces), response(rng, length, table))[:round(RATE * length)]
    hit /= np.max(np.abs(hit))
    # The bogie and car settling after the hit: a short swell of rolling-like noise, no tone.
    t = np.arange(hit.size) / RATE
    swell = band(rng.standard_normal(t.size), 70, 700) * (1 - np.exp(-t / .006)) * np.exp(-t / .08)
    return hit + swell / np.max(np.abs(swell)) * body


def joint(seed):
    rng = np.random.default_rng(seed)
    x = strike(rng, JOINT, .3, rng.uniform(.003, .007))
    return x * np.minimum(1, (x.size / RATE - np.arange(x.size) / RATE) / .03)


def frog(seed):
    rng = np.random.default_rng(seed)
    x = strike(rng, FROG, .4, rng.uniform(.002, .004), bounces=2, body=.45)
    return x * np.minimum(1, (x.size / RATE - np.arange(x.size) / RATE) / .03)


def switch(seed):
    """Switch rail tip, heel joint 45-70 ms later and the loose parts chattering between."""
    rng = np.random.default_rng(seed)
    length = .45
    x = np.zeros(round(RATE * length))
    first = strike(rng, FROG, .35, rng.uniform(.002, .004), bounces=2, body=.45)
    x[:first.size] += first
    at = round(RATE * rng.uniform(.045, .07))
    second = strike(rng, JOINT, .3, rng.uniform(.003, .006))
    x[at:at + second.size] += .7 * second[:x.size - at]
    for _ in range(6):
        at = round(RATE * rng.uniform(.01, .2))
        tick = strike(rng, JOINT, .08, .0005, landing=rng.uniform(.1, .25), bounces=0, body=0)
        x[at:at + tick.size] += tick[:x.size - at] * .25
    return x * np.minimum(1, (length - np.arange(x.size) / RATE) / .03)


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
    for i in range(8):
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
                hit = s[f'joint_{rng.integers(1, 9)}'] * .7
                i = round(t * RATE)
                x[i:i + hit.size] += hit[:x.size - i]
    for a in axles:
        t = (95 + a) / speed
        if t < seconds - .8:
            for name, offset in ((f'switch_{rng.integers(1, 4)}', 0), (f'frog_{rng.integers(1, 3)}', 7 / speed)):
                hit = s[name] * .8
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
