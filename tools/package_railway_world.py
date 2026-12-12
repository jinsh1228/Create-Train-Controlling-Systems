"""Package a closed, verified railwayWorld save. Development dependency: nbtlib 2.0.4."""
import argparse
import hashlib
import gzip
import io
import json
from pathlib import Path
import zipfile

import nbtlib

ROOT = Path(__file__).resolve().parents[1]
NAME = 'cfs-railway-test-0.13.0'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('save', type=Path)
    parser.add_argument('--version', default='0.13.0', choices=['0.13.0', '0.14.0', '0.15.0', '0.16.0'])
    args = parser.parse_args()
    NAME = 'cfs-railway-test-' + args.version
    source = args.save.resolve()
    railways = nbtlib.load(source / 'data/create_tracks.dat')['data']
    assemblies = nbtlib.load(source / 'data/create_frontier_science_train_assemblies.dat')['data']
    infrastructure = nbtlib.load(source / 'data/electroenergetics_infrastructure.dat')['data']
    trains = railways['Trains']
    assert len(trains) == len(assemblies['Trains']) == 4, 'Four real trains and four saved assemblies are required'
    assert {tuple(t['Id']) for t in trains} == {tuple(a['Id']) for a in assemblies['Trains']}
    assert all(a['Valid'] and a['Performance']['Kilograms'] > 0 for a in assemblies['Trains'])
    assert sum(len(g['Points'].get('create:station', [])) for g in railways['RailGraphs']) == 8
    spans = {tuple(sorted((tuple(node['From']), tuple(connection['Pos']))))
             for node in infrastructure['Catenary'] for connection in node['Connections']}
    capacity = args.version == '0.16.0'
    assert len(spans) == (99 if capacity else 48), 'Three complete catenary runs are required'
    if capacity:
        assert all(c.get('CFSHighCapacity', 0) for node in infrastructure['Catenary'] for c in node['Connections'])
        assert all(a['Performance']['Version'] == 2 for a in assemblies['Trains'])
    for train in trains:
        assert train['Runtime']['Paused'] == 1 and abs(train['Speed']) < 1e-6, 'Park and pause every train before packaging'
        assert train['DoubleEnded'] == 1 and train['CEECreativeSource'] == 0 and (args.version in {'0.14.0', '0.15.0'} or train['CEEAccumulators'] == 0)
        assert train['Carriages'][0]['FrontConductor'] == train['Carriages'][0]['BackConductor'] == 1
    level = nbtlib.load(source / 'level.dat')
    data = level['Data']
    data['LevelName'] = nbtlib.String('CTCS Railway Test ' + args.version)
    data['SpawnX'], data['SpawnY'], data['SpawnZ'] = nbtlib.Int(12), nbtlib.Int(-59), nbtlib.Int(-8)
    data['SpawnAngle'] = nbtlib.Float(45)
    player = data['Player']
    player['Pos'] = nbtlib.List[nbtlib.Double]([28, -40, 24])
    player['Rotation'] = nbtlib.List[nbtlib.Float]([90, 33])
    player['Motion'] = nbtlib.List[nbtlib.Double]([0, 0, 0])
    player['FallDistance'] = nbtlib.Float(0)
    player['abilities']['flying'] = nbtlib.Byte(1)
    player['abilities']['mayfly'] = nbtlib.Byte(1)
    for key in ('RootVehicle', 'ShoulderEntityLeft', 'ShoulderEntityRight', 'enteredNetherPosition'):
        player.pop(key, None)
    if args.version in {'0.14.0', '0.15.0'}:
        assert all(t['CEEAccumulators'] == 2 and t['CEEAccumulatorCharge'] > 0 for t in trains)
    metadata = {
        'world': NAME, 'minecraft': '1.21.1', 'cfs': args.version, 'neoforge': '21.1.228',
        'create': '6.0.10', 'cee': '1.21.1-1.1.4', 'cdg': '1.21.1-1.3.15',
        'create_plant_ref': ('19c70d79a143a86fb2c5c0bd38075a74e3f578a0' if capacity else '3c7203c5c8e960f8551f78588eac6e0070ccd74e'),
        'real_trains': 4, 'catenary_spans': len(spans), 'verification': ('All four native trains completed FAR and returned HOME; 512-block high-capacity feeder spacing; no onboard batteries; schedules paused.' if capacity else 'Native GTO/IGBT/SiC trains completed unpowered round trips with measured battery regeneration; all four trains parked with paused schedules.' if args.version == '0.15.0' else 'All four native trains completed FAR and returned HOME; schedules paused.'),
        'battery_test': ('Native scheduled braking recovers battery charge with both CEE sources at 0 V' if args.version == '0.15.0' else 'Native scheduled battery traction with both shared CEE sources disconnected' if args.version == '0.14.0' else None),
        'trains': [{'name': json.loads(str(t['Name'])), 'id': list(map(int, t['Id'])), 'paused': bool(t['Runtime']['Paused']), 'battery_count': int(t['CEEAccumulators']), 'charge': float(t['CEEAccumulatorCharge'])} for t in trains],
        'assemblies': [{'id': list(map(int, a['Id'])), 'mass_kg': float(a['Performance']['Kilograms']),
                        'rated_watts': float(a['Performance']['RatedWatts']), 'mass_source': str(a['MassSource']),
                        'performance_version': int(a['Performance'].get('Version', 1)),
                        'seconds_to_95_percent': float(a['Performance']['SecondsTo95']),
                        'sound_profiles': [str(c.get('SoundProfile', '')) for c in a['Cars']]} for a in assemblies['Trains']],
    }
    output = ROOT / 'worlds' / f'{NAME}.zip'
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
            info = zipfile.ZipInfo(f'{NAME}/{relative.as_posix()}', date_time=(2026, 11, 13, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, content, compresslevel=9)
        guide_info = zipfile.ZipInfo(f'{NAME}/TESTING.txt', date_time=(2026, 11, 13, 0, 0, 0))
        guide_info.compress_type = zipfile.ZIP_DEFLATED
        archive.writestr(guide_info,
                         f'CTCS 鉄道試験ワールド {args.version}\n'
                         '4本ともHOMEに停車・往復時刻表は一時停止。空の手でブレイズバーナーの運転手を右クリックして再開。\n'
                         'GTO/IGBT/SiCは共通DC 3000 V架線給電。Dieselは専用タンクの燃料で走行。\n'
                         '導入、必要MOD、座標、操作、停電・増設給電・重量試験の詳しい説明:\n'
                         'https://github.com/jinsh1228/Create-Train-Controlling-Systems/blob/main/worlds/README.md\n')
    assert output.stat().st_size <= 8 * 1024 * 1024, 'Discord artifact size limit exceeded'
    if capacity:
        from audit_railway_power import audit_world, region_chunks
        chunks = {}
        for path in (source / 'region').glob('*.mca'):
            for chunk in region_chunks(path.read_bytes()):
                chunks[(int(chunk['xPos']), int(chunk['zPos']))] = chunk
        # Validate the operating route and assembly apron; the source occupies x=20 beyond it.
        for x in range(-512, 17):
            for z in (0, 16, 32, 48):
                chunk = chunks[(x // 16, z // 16)]
                section, = [s for s in chunk['sections'] if int(s['Y']) == -4]
                states = section['block_states']
                palette = states['palette']
                bits = max(4, (len(palette) - 1).bit_length())
                index = (4 << 8) | ((z % 16) << 4) | (x % 16)
                per_long = 64 // bits
                selected = 0 if len(palette) == 1 else (int(states['data'][index // per_long]) >> ((index % per_long) * bits)) & ((1 << bits) - 1)
                assert str(palette[selected]['Name']) == 'create:track', f'Test route has a gap at {(x, -60, z)}'
        audit = audit_world(output)
        assert len(audit['sources']) == 4
        assert all(s['settings_match_device'] and s['device_volts'] == 3000 and s['ac_frequency'] == 0 for s in audit['sources'])
        metadata['source_settings'] = audit['sources']
        metadata['feeder_spacing_blocks'] = 512
        metadata['continuous_track_blocks_checked'] = 4 * 529
        metadata['final_max_wire_heat_index'] = max(float(c.get('Temperature', 0)) for n in infrastructure['Catenary'] for c in n['Connections'])
        metadata['wire'] = {'type': 'create_train_controlling_systems:high_capacity', 'copper_resistance_multiplier': .5,
                            'continuous_amperes': 2000, 'operating_limit_volts': 30000}
    metadata['zip_bytes'] = output.stat().st_size
    metadata['sha256'] = hashlib.sha256(output.read_bytes()).hexdigest()
    (output.parent / ('manifest-' + args.version + '.json')).write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + '\n')
    sums = output.parent / 'SHA256SUMS'
    existing = [line for line in sums.read_text().splitlines() if not line.endswith(output.name)] if sums.exists() else []
    sums.write_text('\n'.join(existing + [f"{metadata['sha256']}  {output.name}"]) + '\n')
    print(json.dumps(metadata, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
