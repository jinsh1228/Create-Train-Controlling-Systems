#!/usr/bin/env python3
"""Package a closed long-distance railway save after native four-train route verification."""
import argparse
import gzip
import hashlib
import io
import re
import json
from pathlib import Path
import zipfile
import zlib
import nbtlib
from audit_railway_power import audit_world, region_chunks

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.22.1'
NAME = 'cfs-railway-test-' + VERSION
VOLTS = 10000
HILL = 8
RNR = '9330d5352945de50a2b5c90a683316ca1d85e7e2'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('save', type=Path)
    parser.add_argument('--verification-log', required=True, type=Path)
    args = parser.parse_args()
    source = args.save.resolve()
    log = args.verification_log.read_text()
    assert 'LONG RAIL WORLD built' in log and f'nominal {VOLTS:.1f} V' in log, 'The save must be generated for the catenary voltage'
    assert 'LONG RAIL VERIFY ALL PASSED' in log, 'A complete four-train run must pass before distribution'
    passes = {}
    for name in ('Diesel', 'GTO', 'IGBT', 'SiC'):
        found = re.search(r'LONG RAIL VERIFY PASSED ' + name + r': (.*)', log)
        assert found, 'Missing round trip: ' + name
        passes[name] = found.group(1).strip()
    config = (source / 'serverconfig' / 'create_frontier_science-server.toml').read_text()
    assert re.search(r'nominalVoltage\s*=\s*10000(\.0)?\b', config), 'The world server config must rate the trains for the 10 kV line'
    railways = nbtlib.load(source / 'data/create_tracks.dat')['data']
    assemblies = nbtlib.load(source / 'data/create_frontier_science_train_assemblies.dat')['data']
    infrastructure = nbtlib.load(source / 'data/electroenergetics_infrastructure.dat')['data']
    trains = railways['Trains']
    assert len(trains) == len(assemblies['Trains']) == 4
    assert {tuple(t['Id']) for t in trains} == {tuple(a['Id']) for a in assemblies['Trains']}
    stations = [(g, s) for g in railways['RailGraphs'] for s in g['Points'].get('create:station', [])]
    assert len(stations) == 14, 'Five passenger locations in both directions plus four depot roads'
    graph_ids = {tuple(g['Id']) for g, _ in stations}
    assert len(graph_ids) == 1 and {tuple(t['Graph']) for t in trains} == graph_ids, 'Every station and train must share one connected track network'
    assert all(a['Valid'] and a['Performance']['Kilograms'] > 0 and a['Performance']['Version'] == 3 for a in assemblies['Trains'])
    assert all(t['Runtime']['Paused'] and abs(t['Speed']) < 1e-6 and not t['Derailed'] and not t['CEECreativeSource'] for t in trains)
    assert sorted(int(t['CEEAccumulators']) for t in trains) == [0, 4, 4, 4]
    assert all(int(t['CEEAccumulators']) == 0 or float(t['CEEAccumulatorCharge']) > 0 for t in trains)
    spans = {tuple(sorted((tuple(n['From']), tuple(c['Pos'])))) for n in infrastructure['Catenary'] for c in n['Connections']}
    assert all(c.get('CFSHighCapacity', 0) for n in infrastructure['Catenary'] for c in n['Connections'])
    assert all(int(n['From'][0]) <= 1792 for n in infrastructure['Catenary']), 'The terminal branch must have no overhead line'
    limit_points = [(g, p) for g in railways['RailGraphs'] for p in g['Points'].get('create_train_controlling_systems:speed_limit', [])]
    assert len(limit_points) == 13, 'Trunk curves both ways, four depot exits and their lift, hill halt both ways'
    assert sorted(int(p['Limit']) for _, p in limit_points) == [0] * 5 + [25] * 4 + [45] * 2 + [60] * 2
    assert all(int(n['From'][1]) == -51 for n in infrastructure['Catenary']), 'Catenary must be ten blocks above the ground block at Y=-61'
    chunks = {}
    for path in (source / 'region').glob('*.mca'):
        for chunk in region_chunks(path.read_bytes()):
            chunks[(int(chunk['xPos']), int(chunk['zPos']))] = chunk

    def block(x, y, z):
        chunk = chunks[(x // 16, z // 16)]
        section, = [s for s in chunk['sections'] if int(s['Y']) == y // 16]
        states = section['block_states']; palette = states['palette']
        index = ((y % 16) << 8) | ((z % 16) << 4) | (x % 16)
        bits = max(4, (len(palette) - 1).bit_length()); per_long = 64 // bits
        selected = 0 if len(palette) == 1 else (int(states['data'][index // per_long]) >> ((index % per_long) * bits)) & ((1 << bits) - 1)
        return str(palette[selected]['Name'])

    checked = 0
    for node in infrastructure['Catenary']:
        x, y, z = map(int, node['From'])
        assert block(x, y, z) == 'electroenergetics:catenary_holder', 'Missing raised holder'
        assert block(x, y - 3, z) != 'electroenergetics:catenary_holder', 'Old holder remains below the raised line'
    for x1, z1, x2, z2, y in [(-32, 96, 512, 96, -60), (-32, 108, 512, 108, -60), (640, 224, 640, 352, -60), (628, 224, 628, 352, -60),
                              (768, 480, 1920, 480, -60), (2048, 480, 2304, 480, -60 + HILL), (2432, 480, 2944, 480, -60),
                              (768, 492, 1664, 492, -60)] + [(-32, z, 96, z, -60) for z in (0, 16, 32, 48)]:
        dx = 0 if x1 == x2 else 1; dz = 0 if z1 == z2 else 1
        for n in range(abs(x2 - x1) + abs(z2 - z1) + 1):
            pos = (x1 + dx * n, y, z1 + dz * n)
            assert block(*pos) == 'create:track', 'Broken straight track at ' + str(pos)
            checked += 1
    curves = [c for chunk in chunks.values() for be in chunk.get('block_entities', []) if str(be['id']) == 'create:track'
              for c in be.get('Connections', []) if c.get('Primary', 0)]
    assert len(curves) == 12, 'Four trunk bends, four depot approaches, one branch merge, one crossover and the two hill grades'
    signs = [be for chunk in chunks.values() for be in chunk.get('block_entities', []) if str(be['id']) == 'create_train_controlling_systems:speed_limit_sign']
    assert len(signs) == 13
    signals = [be for chunk in chunks.values() for be in chunk.get('block_entities', []) if str(be['id']) == 'create:track_signal']
    assert len(signals) == 26, 'Thirteen paired signal boundaries'
    level = nbtlib.load(source / 'level.dat'); data = level['Data']
    data['LevelName'] = nbtlib.String('CTCS Railway Test ' + VERSION)
    data['SpawnX'], data['SpawnY'], data['SpawnZ'] = nbtlib.Int(12), nbtlib.Int(-59), nbtlib.Int(-12)
    player = data['Player']
    player['playerGameType'] = nbtlib.Int(1)
    player['Pos'] = nbtlib.List[nbtlib.Double]([24, -42, 76])
    player['Rotation'] = nbtlib.List[nbtlib.Float]([165, 35])
    player['Motion'] = nbtlib.List[nbtlib.Double]([0, 0, 0]); player['FallDistance'] = nbtlib.Float(0)
    player['abilities']['flying'] = nbtlib.Byte(1); player['abilities']['mayfly'] = nbtlib.Byte(1)
    for key in ('RootVehicle', 'ShoulderEntityLeft', 'ShoulderEntityRight', 'enteredNetherPosition'):
        player.pop(key, None)
    output = ROOT / 'worlds' / (NAME + '.zip')
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for path in sorted(source.rglob('*')):
            if not path.is_file() or path.is_symlink(): continue
            relative = path.relative_to(source)
            if relative.parts[0] in {'playerdata', 'advancements', 'stats', 'backups'} or path.name in {'session.lock', 'level.dat_old', 'TESTING.txt'}: continue
            if path.suffix in {'.log', '.lock', '.bak', '.tmp'}: continue
            if relative.as_posix() == 'level.dat':
                buffer = io.BytesIO(); level.write(buffer); content = gzip.compress(buffer.getvalue(), mtime=0)
            else: content = path.read_bytes()
            info = zipfile.ZipInfo(f'{NAME}/{relative.as_posix()}', date_time=(2026, 11, 17, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, content, compresslevel=9)
        archive.writestr(f'{NAME}/TESTING.txt', (
            f'CTCS {VERSION} 鉄道試験\n'
            'スポーンは4線の車両基地。Diesel/GTO/IGBT/SiC、時刻表は一時停止。\n'
            f'電化複線3駅→無電化単線2駅（勾配の頂上に04 Hill Halt）。架線はDC {VOLTS} V、公称電圧も{VOLTS} V。\n'
            '速度制限標識：基地出口25、本線カーブ60、Hill Halt前後45 km/h。ATSはDiesel/IGBT/SiCに搭載、GTOは非搭載。\n'
            '空の手で運転手を右クリックして時刻表再開。手動は運転装置を操作。\n'
            'Q=制動、Z=力行、X=N、E=EB、ESC=離脱、T=TASC、P=ATS開放。\n'
            'https://github.com/jinsh1228/Create-Train-Controlling-Systems/blob/main/worlds/README.md\n'))

    assert output.stat().st_size <= 8 * 1024 * 1024
    audit = audit_world(output)
    assert len(audit['sources']) == 20
    assert all(s['settings_match_device'] and s['device_volts'] == VOLTS and s['ac_frequency'] == 0 for s in audit['sources'])
    metadata = {'world': NAME, 'minecraft': '1.21.1', 'cfs': VERSION, 'create': '6.0.10', 'cee': '1.21.1-1.1.4',
        'create_plant_ref': RNR, 'catenary_volts': VOLTS, 'nominal_traction_volts': VOLTS, 'real_trains': 4, 'forced_route_chunks': len(nbtlib.load(source / 'data/chunks.dat')['data']['Forced']),
        'passenger_locations': 5, 'native_station_points': 14, 'double_track_stations': 3, 'unpowered_single_track_stations': 2,
        'curves': len(curves), 'signal_blocks': 13, 'signal_blocks_on_terminal_branch': 1, 'catenary_spans': len(spans),
        'ground_block_y': -61, 'catenary_holder_y': -51, 'catenary_height_above_ground_block': 10,
        'catenary_holders': len(infrastructure['Catenary']), 'assembly_performance_version': 3,
        'straight_track_blocks_checked': checked, 'speed_limit_signs': len(signs), 'branch_summit_rise_blocks': HILL,
        'verification_runs': passes, 'sources': audit['sources'], 'trunk_feeder_spacing_blocks': 'approximately 512 along the route; end and depot feeds are closer',
        'verification': 'All four native scheduled trains visited the five passenger locations in both directions, ran under the 25/45/60 km/h signs and over the hill summit, and returned to their own depot; electric trains drove the branch on battery without overhead power.',
        'trains': [{'name': json.loads(str(t['Name'])), 'id': list(map(int, t['Id'])), 'paused': bool(t['Runtime']['Paused']),
                    'batteries': int(t['CEEAccumulators']), 'charge': float(t['CEEAccumulatorCharge'])} for t in trains],
        'zip_bytes': output.stat().st_size, 'sha256': hashlib.sha256(output.read_bytes()).hexdigest()}
    output.with_name(f'manifest-{VERSION}.json').write_text(json.dumps(metadata, ensure_ascii=False, indent=2) + '\n')
    sums = output.parent / 'SHA256SUMS'; lines = [l for l in sums.read_text().splitlines() if not l.endswith(output.name)]
    sums.write_text('\n'.join(lines + [f"{metadata['sha256']}  {output.name}"]) + '\n')
    print(json.dumps(metadata, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
