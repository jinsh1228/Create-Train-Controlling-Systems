"""Package the verified Koya / Semboku save. Development dependency: nbtlib 2.0.4.

The save must come from `./gradlew -PkoyaWorld=build -PkoyaDesign=<design.json> runServer` and must hold no train.
Usage: python3 tools/package_koya_world.py <save dir> <design.json> [--version 0.3] [--test-report report.json]
"""
import argparse
import gzip
import hashlib
import io
import json
from pathlib import Path
import zipfile

import nbtlib

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('save', type=Path)
    parser.add_argument('design', type=Path)
    parser.add_argument('--version', default='0.3')
    parser.add_argument('--test-report', type=Path)
    args = parser.parse_args()
    name = f'cfs-nankai-koya-semboku-{args.version}'
    source = args.save.resolve()
    design = json.loads(args.design.read_text(encoding='utf-8'))
    tracks = nbtlib.load(source / 'data/create_tracks.dat')['data']
    assert len(tracks['Trains']) == 0, 'The distributable save must hold no train'
    stations, signals = 0, 0
    station_names = set()
    for graph in tracks['RailGraphs']:
        points = graph['Points'] if 'Points' in graph else {}
        for entry in points.get('create:station', []):
            stations += 1
            station_names.add(str(entry['Name']))
        signals += len(points.get('create:signal', []))
    expected = {s['name'] for s in design['stations']}
    assert station_names == expected, f'Station names differ: missing {sorted(expected - station_names)}, extra {sorted(station_names - expected)}'
    assert stations == len(design['stations']), f'{stations} station points for {len(design["stations"])} platform tracks'
    spellings = nbtlib.load(source / 'data/create_frontier_science_lcd_station_names.dat')['data']['Stations']
    stored = {str(e['Name']): e for e in spellings}
    missing = [n for n in expected if n not in stored]
    assert not missing, f'No kanji/hiragana/English spellings for {missing}'
    for n in expected:
        e = stored[n]
        assert all(str(e[k]).strip() for k in ('Kanji', 'Kana', 'En')), f'Empty spelling for {n}'
    forced = nbtlib.load(source / 'data/chunks.dat')['data']['Forced']
    assert len(forced) == 0, 'Forced chunks must be released before packaging'
    config = (source / 'serverconfig/create_frontier_science-server.toml').read_text()
    assert 'nominalVoltage = 10000.0' in config, 'The world must carry nominalVoltage = 10000.0'
    infrastructure = nbtlib.load(source / 'data/electroenergetics_infrastructure.dat')['data']
    spans = {tuple(sorted((tuple(node['From']), tuple(c['Pos']))))
             for node in infrastructure['Catenary'] for c in node['Connections']}
    level = nbtlib.load(source / 'level.dat')
    data = level['Data']
    data['LevelName'] = nbtlib.String('CFS 南海高野線・泉北線')
    spawn = design['spawn']
    data['SpawnX'], data['SpawnY'], data['SpawnZ'] = nbtlib.Int(spawn[0]), nbtlib.Int(spawn[1]), nbtlib.Int(spawn[2])
    data['SpawnAngle'] = nbtlib.Float(0)
    data['Difficulty'] = nbtlib.Byte(0)
    data['GameType'] = nbtlib.Int(1)
    data['allowCommands'] = nbtlib.Byte(1)
    data.pop('Player', None)
    metadata = {
        'world': name, 'cfs': args.version, 'minecraft': '1.21.1', 'neoforge': '21.1.249', 'create': '6.0.10',
        'cee': '1.21.1-1.1.4', 'create_plant_ref': 'a052d23762fbee510409b0d8b4c783b308987b44',
        'catenary_volts': design['volts'], 'platform_tracks': stations, 'signal_boundaries': signals,
        'catenary_spans': len(spans), 'feeders': len(design['feeders']), 'catenary_holders': len({tuple(p) for line in design['cat_lines'] for p in line}),
        'trains_in_save': 0,
        'stations': [{'name': n, 'spellings': [str(stored[n].get('Kanji', '')), str(stored[n].get('Kana', '')), str(stored[n].get('En', ''))]}
                     for n in sorted(expected)],
    }
    if args.test_report:
        metadata['verification'] = json.loads(args.test_report.read_text(encoding='utf-8'))
    output = ROOT / 'worlds' / f'{name}.zip'
    output.parent.mkdir(exist_ok=True)
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for path in sorted(source.rglob('*')):
            if not path.is_file() or path.is_symlink():
                continue
            relative = path.relative_to(source)
            if relative.parts[0] in {'playerdata', 'advancements', 'stats', 'backups'} or path.name in {'session.lock', 'level.dat_old', 'TESTING.txt'}:
                continue
            if path.suffix in {'.log', '.lock', '.bak', '.tmp'}:
                continue
            if relative.as_posix() == 'level.dat':
                buffer = io.BytesIO()
                level.write(buffer)
                content = gzip.compress(buffer.getvalue(), mtime=0)
            else:
                content = path.read_bytes()
            info = zipfile.ZipInfo(f'{name}/{relative.as_posix()}', date_time=(2026, 11, 23, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, content, compresslevel=9)
    assert output.stat().st_size <= 95 * 1024 * 1024, f'{output.stat().st_size} bytes exceeds the GitHub file limit'
    metadata['zip_bytes'] = output.stat().st_size
    metadata['sha256'] = hashlib.sha256(output.read_bytes()).hexdigest()
    (output.parent / f'manifest-koya-{args.version}.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + '\n')
    sums = output.parent / 'SHA256SUMS'
    existing = [line for line in sums.read_text().splitlines() if not line.endswith(output.name)] if sums.exists() else []
    sums.write_text('\n'.join(existing + [f"{metadata['sha256']}  {output.name}"]) + '\n')
    print(json.dumps({k: v for k, v in metadata.items() if k != 'stations'}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
