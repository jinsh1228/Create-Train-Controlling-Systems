#!/usr/bin/env python3
"""Original rail joint, turnout, rolling, curve and brake sounds for heavy cars. No recordings are used.

Requires numpy, scipy and ffmpeg (with Vorbis) only to regenerate the checked-in Ogg files.
Pass --demo OUT.wav to also write OUT_70kmh.wav (plain line), OUT_turnout_40kmh.wav (a turnout at 40 km/h),
OUT_curve_35kmh.wav (a tight curve) and OUT_stop_45kmh.wav (braking to a stop).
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
    """Switch rail tip: one heavy strike and the loose parts chattering after it. The heel joint and the crossing
    are separate sounds played 6 and 16 blocks later by RailSounds."""
    rng = np.random.default_rng(seed)
    length = .45
    x = np.zeros(round(RATE * length))
    first = strike(rng, FROG, .35, rng.uniform(.002, .004), bounces=2, body=.45)
    x[:first.size] += first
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


def unit(x):
    return x / (np.sqrt(np.mean(x ** 2)) + 1e-12)


def slow(rng, n, cut):
    """Smooth random control signal with unit spread, varying below cut Hz."""
    return unit(lowpass(rng.standard_normal(n), cut, 2))


def ring(x, modes):
    """Pass x through a bank of narrow resonances (frequency, Q, level): the steel wheel or brake ringing. Metal
    sounds metallic because its modes are many, narrow and not harmonic; a sine and its overtones sound electronic."""
    out = np.zeros_like(x)
    for f, q, level in modes:
        b, a = signal.iirpeak(f, q, fs=RATE)
        out += unit(signal.lfilter(b, a, x)) * level
    return out


def stick_slip(rng, n, modes, hop, jitter, gate):
    """Slip pulses of the stick-slip cycle at the ringing mode's period, with period jitter and uneven strength;
    the mode hops between the given frequencies. Run through the resonances, this rings like loaded steel."""
    x = np.zeros(n)
    t = 0.0
    f = modes[rng.integers(len(modes))]
    change = rng.uniform(*hop)
    drift = slow(rng, n, 1.5)
    while True:
        i = int(t * RATE)
        if i >= n:
            break
        x[i] += gate[i] * rng.uniform(.6, 1.4)
        if t > change:
            f = modes[rng.integers(len(modes))]
            change = t + rng.uniform(*hop)
        t += 1 / (f * (1 + .004 * drift[i])) * (1 + jitter * rng.standard_normal())
    return x


def crackle(rng, n, rate):
    """Sparse random contact impacts, rate per second, for the grit of metal sliding on metal."""
    x = np.zeros(n)
    hits = rng.integers(0, n, round(rate * n / RATE))
    x[hits] = rng.uniform(.3, 1, hits.size) * rng.choice([-1, 1], hits.size)
    return x


# Flange noise level by frequency (Hz, dB), measured on a commuter EMU taking a tight curve (owner's reference):
# a broad hiss rising from 2 kHz to a plateau at 6-10 kHz, about 20 dB over the rolling noise up there.
FLANGE = [(500, -40), (1000, -22), (2000, -15), (3000, -12), (4000, -8), (5000, -6), (6000, 1), (10000, 0),
          (12000, -3), (14000, -8), (16000, -18), (22050, -40)]


def shaped(noise, curve):
    """Noise with the given spectral envelope (Hz, dB), filtered circularly."""
    spectrum = np.fft.rfft(noise)
    freq = np.fft.rfftfreq(noise.size, 1 / RATE)
    f, db = zip(*curve)
    return np.fft.irfft(spectrum * 10 ** (np.interp(freq, f, db) / 20), noise.size)


def flange_shape(noise, rng):
    """Curve noise: the flange scraping the rail gauge face. In the recordings it is a broad high hiss with a few
    narrow wheel modes (4.9-8.5 kHz, about 20 Hz wide) ringing inside it, each swelling and fading over seconds;
    the level wanders slowly (mostly under 2 Hz), never fluttering fast. A rough scrape down to 1.2 kHz comes and
    goes on top."""
    n = noise.size
    hiss = unit(shaped(noise, FLANGE))
    centers = [rng.uniform(4800, 5000), rng.uniform(6250, 6450), rng.uniform(7150, 7350), rng.uniform(8400, 8650)]
    excite = rng.standard_normal(n)
    tones = np.zeros(n)
    for f in centers:
        # Narrow noise band, about 20 Hz wide, with its own slow swell.
        b, a = signal.iirpeak(f, f / 20, fs=RATE)
        swell = np.clip(slow(rng, n, .4) * .6 + .2, 0, None) ** 1.5
        tones += unit(signal.lfilter(b, a, excite)) * swell
    scrape = unit(band(rng.standard_normal(n), 1200, 5000)) * np.clip(slow(rng, n, .5) - .3, 0, None)
    level = 10 ** (4 * np.clip(slow(rng, n, .8), -2, 2) / 20) * (1 + .1 * slow(rng, n, 4))
    return (hiss + .9 * tones + .5 * scrape) * level


BRAKE_MODES = [(900, 70, .4), (1650, 90, .5), (2650, 120, .45), (3300, 140, .5), (4300, 160, .4), (5600, 180, .3)]


def brake_shape(noise, rng):
    """Brake shoes on the wheel tread: rough rushing friction, shoe chatter and grit ringing the wheel."""
    n = noise.size
    chatter = np.clip(1 + .45 * slow(rng, n, 35), .1, 2.5)
    grit = crackle(rng, n, 600) * chatter
    return (unit(band(noise, 400, 3500)) * chatter + .3 * unit(band(noise, 3500, 8000))
            + .3 * unit(band(noise, 120, 400)) + .6 * unit(ring(grit, BRAKE_MODES)))


def brake_squeal_shape(noise, rng):
    """The squeal of shoes just before stopping: stick-slip ringing a wheel mode near 2.2 kHz, over the friction."""
    n = noise.size
    f0 = rng.uniform(2100, 2300)
    modes = BRAKE_MODES + [(f0, 500, 1.0), (f0 * 2.71, 300, .35), (f0 * 1.58, 250, .25)]
    swell = np.clip(.75 + .35 * slow(rng, n, 2), .25, 1.3)
    tone = ring(stick_slip(rng, n, [f0], (5, 5), .006, swell), modes)
    return unit(tone) + .3 * unit(band(noise, 800, 5000))


def normalize(x, peak=.89, drive=1.3):
    x = np.tanh(x / np.max(np.abs(x)) * drive)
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


# Band levels (dB, relative to 250-500 Hz) measured from trackside recordings of Japanese EMUs passing jointed track
# at 70-100 km/h, given by the owner as references. Only these numbers are used; the recordings are not included.
# HIT is a joint strike minus the rolling noise around it, BED the rolling noise between strikes. Real strikes put
# their energy at 120-1000 Hz and fall about 15 dB by 2 kHz; a bright 2.5-5 kHz ring is what reads as synthetic.
BANDS = [60, 120, 250, 500, 1000, 2000, 3000, 4000, 6000, 8000, 12000]
HIT = [-6.8, .5, 0, -6, -13.8, -16, -22.8, -28.3, -30.3, -38.7]
BED = [-2.5, 5, 0, -4.2, -14, -18, -22.6, -27, -29.5, -38.5]


def match(x, target, loop=False):
    """Equalize x so its band levels follow target (dB per BANDS band, relative to 250-500 Hz). The gain curve is
    smooth, so the strike keeps its sharp onset; a loop is filtered circularly so it stays seamless."""
    size = x.size if loop else 1 << int(np.ceil(np.log2(x.size * 2)))
    spectrum = np.fft.rfft(x, size)
    freq = np.fft.rfftfreq(size, 1 / RATE)
    power = np.abs(spectrum) ** 2
    have = np.array([10 * np.log10(power[(freq >= a) & (freq < b)].mean() + 1e-20) for a, b in zip(BANDS, BANDS[1:])])
    gain = np.array(target) - (have - have[2])
    centers = np.sqrt(np.array(BANDS[:-1]) * np.array(BANDS[1:]))
    curve = np.interp(np.log(np.maximum(freq, 1)), np.log(centers), gain)
    return np.fft.irfft(spectrum * 10 ** (curve / 20), size)[:x.size]


def sounds():
    out = {}
    for i in range(8):
        out[f'joint_{i + 1}'] = normalize(match(joint(2501 + i), HIT))
    for i in range(3):
        out[f'switch_{i + 1}'] = normalize(match(switch(3301 + i), HIT))
    for i in range(2):
        out[f'frog_{i + 1}'] = normalize(match(frog(4101 + i), HIT))
    out['rolling'] = normalize(match(loop(5101, 6, rolling_shape), BED, loop=True), .7)
    out['rolling_inside'] = normalize(loop(5201, 6, inside_shape), .7)
    out['roar'] = normalize(match(loop(5301, 5, roar_shape), BED, loop=True), .6)
    # Driven harder: the hiss must stand 15-20 dB over the rolling noise above 4 kHz, and Minecraft caps volume at 1.
    out['flange'] = normalize(loop(5401, 10, flange_shape), .89, 3)
    out['brake'] = normalize(loop(5501, 5, brake_shape), .6)
    out['brake_squeal'] = normalize(loop(5601, 5, brake_squeal_shape), .7)
    return out


def pitched(loop, pitch, n):
    """A loop played back at a pitch, as Minecraft does, tiled to n samples."""
    pos = (np.arange(n) * pitch) % loop.size
    return np.interp(pos, np.arange(loop.size), loop)


def demo(s, path, kmh=70, turnout=False, seconds=10.0, curve=False):
    """A 4-car train (20 m cars, bogie centres 14 m apart, 2.1 m wheelbase), mixed with the in-game levels:
    rolling pitch and volume, wheel roar and joint volume follow the same speed curves as CarriageRailSoundMixin and
    RailSounds. With turnout, the train runs over a turnout 35 m in.
    Heard from 4 m beside the track at 42 m."""
    speed = kmh / 3.6
    per_tick = speed / 20
    n = round(RATE * seconds)
    level = min(1, per_tick / 1.2) ** .6
    x = pitched(s['rolling'], .8 + .3 * min(1, per_tick / 1.4), n) * level * .56
    x += pitched(s['roar'], 1, n) * level * float(np.clip((per_tick - .35) / .9, 0, 1)) * .42
    if curve:
        # A tight curve: CarriageNoise plays the flange loop at curve * clamp(speed / 4).
        x += pitched(s['flange'], 1, n) * min(1, speed / 4)
    hit_volume = float(np.clip(.3 + speed / 30, .3, .9))
    axles = [car * 20 + bogie + axle for car in range(4) for bogie in (3, 17) for axle in (0, 2.1)]
    rng = np.random.default_rng(7)
    # Listener 4 m beside the track at 31 m, by the joint at 30 m as in the reference recordings. Gain is Minecraft's linear fade times RailSounds' 1/d beyond 6 m.
    def add(name, spot, a, attenuation, gain=1.0):
        t = (spot + a) / speed
        d = float(np.hypot(spot - 31, 4))
        gain *= max(0, 1 - d / attenuation) * min(1, 6 / d)
        if 0 <= t < seconds - .6 and gain > 0:
            hit = s[name] * hit_volume * gain * rng.uniform(.9, 1.05)
            i = round(t * RATE)
            x[i:i + hit.size] += hit[:n - i]
    for a in axles:
        for j in range(-2, 12):
            add(f'joint_{rng.integers(1, 9)}', 5 + 25 * j, a, 40)
        if turnout:
            # Switch rail tip at 35 m, heel joint 6 m and crossing 16 m behind it.
            add(f'switch_{rng.integers(1, 4)}', 35, a, 48, 1.1)
            add(f'joint_{rng.integers(1, 9)}', 41, a, 40)
            add(f'frog_{rng.integers(1, 3)}', 51, a, 48)
    write_wav(path, x / np.max(np.abs(x)) * .9)


def demo_stop(s, path, kmh=45, decel=1.1, seconds=14.0):
    """The same train braking at decel m/s2 to a stop beside a listener on the platform, 3 m from the track."""
    n = round(RATE * seconds)
    t = np.arange(n) / RATE
    v = np.maximum(0, kmh / 3.6 - decel * t)
    front = np.cumsum(v) / RATE
    per_tick = v / 20
    level = np.minimum(1, per_tick / 1.2) ** .6

    def varying(loop, pitch):
        pos = np.cumsum(pitch) % loop.size
        return np.interp(pos, np.arange(loop.size), loop)
    x = varying(s['rolling'], .8 + .3 * np.minimum(1, per_tick / 1.4)) * level * .56
    x += varying(s['roar'], np.ones(n)) * level * np.clip((per_tick - .35) / .9, 0, 1) * .42
    braking = (v > .2).astype(float)
    x += varying(s['brake'], .85 + .25 * np.minimum(1, v / 25)) * braking * np.clip(v / 3, 0, 1) * .45
    x += varying(s['brake_squeal'], np.ones(n)) * braking * np.clip((6 - v) / 3, 0, 1) * np.clip(v / .8, 0, 1) * .6
    stop = front[-1]
    rng = np.random.default_rng(11)
    axles = [car * 20 + bogie + axle for car in range(4) for bogie in (3, 17) for axle in (0, 2.1)]
    for a in axles:
        for j in range(0, 8):
            spot = 5 + 25 * j
            i = int(np.searchsorted(front, spot + a))
            if i >= n - RATE // 2 or v[i] < .2:
                continue
            d = float(np.hypot(spot - (stop - 40), 3))
            gain = max(0, 1 - d / 40) * min(1, 6 / d) * float(np.clip(.3 + v[i] / 30, .3, .9))
            hit = s[f'joint_{rng.integers(1, 9)}'] * gain
            x[i:i + hit.size] += hit[:n - i]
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
        # Plain line at 70 km/h, and a turnout taken at 40 km/h.
        out = Path(args[args.index('--demo') + 1])
        demo(s, out.with_name(out.stem + '_70kmh.wav'), 70)
        demo(s, out.with_name(out.stem + '_turnout_40kmh.wav'), 40, turnout=True, seconds=12.0)
        demo(s, out.with_name(out.stem + '_curve_35kmh.wav'), 35, seconds=10.0, curve=True)
        demo_stop(s, out.with_name(out.stem + '_stop_45kmh.wav'))


if __name__ == '__main__':
    main()
