#!/usr/bin/env python3
"""Turns the handle sounds and the ATS bell of a BVE train into the Ogg files the driver's cab plays.

Try a set without rebuilding the mod:
    python tools/import_handle_sounds.py <source> <pack name>
writes a resource pack to run/resourcepacks/<pack name>. Enable it in Options > Resource Packs; the top pack wins.
Sounds the set does not have keep the mod's own.

Replace the files shipped in the mod with the same conversion, so the set sounds as it did in its pack:
    python tools/import_handle_sounds.py <source> --bundle

The handle files of a set get one common gain, so sets are heard at a similar level and keep their own balance.
The ATS bell gets its own.

<source> is a BVE sound settings file (sound.cfg / sound.txt), or a folder that holds one or sits next to one.
Requires ffmpeg. Source recordings are not kept in the repository; docs/mascon.md names the shipped set.
"""
import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TRAIN = 'assets/create_train_controlling_systems/sounds/train'
# (section, key) of the BVE settings -> file the game plays, under sounds/train.
KEYS = {
    ('master controller', 'up'): 'handle/power_up',
    ('master controller', 'down'): 'handle/power_down',
    ('master controller', 'max'): 'handle/power_max',
    ('master controller', 'min'): 'handle/power_min',
    ('brake handle', 'apply'): 'handle/brake_apply',
    ('brake handle', 'release'): 'handle/brake_release',
    ('brake handle', 'max'): 'handle/brake_max',
    ('brake handle', 'min'): 'handle/brake_min',
    ('reverser', 'on'): 'handle/reverser',
    # The shipped set keeps its single stroke bell (Ding.wav) here. Other ATS plugins may number their sounds differently.
    ('ats', '2'): 'ats_bell',
}


def read(path):
    data = path.read_bytes()
    try:
        return data.decode('utf-8-sig')
    except UnicodeDecodeError:
        return data.decode('cp932', errors='replace')


def settings(source):
    """The settings file itself, or the first one found in the folder or beside it."""
    source = Path(source)
    if source.is_file():
        return source
    for folder in (source, source.parent):
        found = sorted(path for path in folder.iterdir()
                       if path.suffix.lower() in ('.cfg', '.txt') and '[master controller]' in read(path).lower())
        if found:
            return found[0]
    sys.exit(f'No BVE sound settings with a [Master Controller] section in or next to {source}')


def mapping(config):
    """Game name -> recording, for the handle keys the settings assign."""
    section = ''
    files = {}
    for line in read(config).splitlines():
        line = line.split(';')[0].split('#')[0].strip()
        if line.startswith('['):
            section = line.strip('[] ').lower()
        elif '=' in line:
            key, value = (part.strip() for part in line.split('=', 1))
            name = KEYS.get((section, key.lower()))
            if name and value:
                files[name] = config.parent / value.replace('\\', '/')
    return files


def peak(path):
    report = subprocess.run(['ffmpeg', '-hide_banner', '-nostats', '-i', str(path), '-af', 'volumedetect', '-f', 'null', '-'],
                            capture_output=True, text=True, errors='replace').stderr
    return float(re.search(r'max_volume: (-?[\d.]+) dB', report).group(1))


def main(source, name):
    config = settings(source)
    files = {game: path for game, path in mapping(config).items() if path.is_file()}
    if not files:
        sys.exit(f'{config} assigns no cab recordings that exist')
    bundle = name == '--bundle'
    pack = ROOT / 'src/main/resources' if bundle else ROOT / 'run/resourcepacks' / name
    # One gain for all handle sounds keeps their own balance, and the bell has its own. The loudest peak of each lands
    # near -3 dBFS, which leaves room for the overshoot of lossy coding.
    gains = {}
    for game, path in files.items():
        group = game.rpartition('/')[0]
        gains[group] = min(gains.get(group, 99), -3 - peak(path))
    print(f'{config}\n-> {pack / TRAIN}')
    for game in sorted(KEYS.values()):
        if game not in files:
            print(f'  {game:20} not in this set')
            continue
        gain = gains[game.rpartition('/')[0]]
        (pack / TRAIN / game).parent.mkdir(parents=True, exist_ok=True)
        # bitexact fixes the stream serial number, so converting the same recording again gives the same bytes.
        subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', '-i', str(files[game]), '-map_metadata', '-1', '-ac', '1',
                        *(['-af', f'volume={gain:.1f}dB'] if gain else []), '-c:a', 'libvorbis', '-q:a', '5',
                        '-fflags', '+bitexact', '-flags:a', '+bitexact', str(pack / TRAIN / f'{game}.ogg')], check=True)
        print(f'  {game:20} <- {files[game].relative_to(config.parent)} ({gain:+.1f} dB)')
    if not bundle:
        # Resource pack format 34 is Minecraft 1.21.1.
        (pack / 'pack.mcmeta').write_text(json.dumps({'pack': {'pack_format': 34, 'description': f'CTCS cab sounds: {name}'}}, indent=2),
                                          encoding='utf-8')


if __name__ == '__main__':
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
