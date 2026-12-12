"""Package the verified dispatch test save built by -PdispatchTestWorld into worlds/."""
import argparse
import hashlib
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.22.36'
NAME = f'cfs-dispatch-test-{VERSION}'
SKIPPED_DIRS = {'playerdata', 'advancements', 'stats', 'backups'}
SKIPPED_FILES = {'session.lock', 'level.dat_old'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('save', type=Path, nargs='?', default=ROOT / 'run' / 'saves' / NAME)
    args = parser.parse_args()
    source = args.save.resolve()
    proof = json.loads((source / 'dispatch-test-verification.json').read_text(encoding='utf-8'))
    assert proof['world'] == NAME and proof['passed'], proof
    config = json.loads((source / 'serverconfig' / 'cfs-rail-services.json').read_text(encoding='utf-8'))
    assert set(config['routes']) == {'main', 'izumi'} and len(config['singleTracks']) == 4 and len(config['refuges']) == 4
    output = ROOT / 'worlds' / f'{NAME}.zip'
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for path in sorted(source.rglob('*')):
            relative = path.relative_to(source)
            if path.is_dir() or relative.parts[0] in SKIPPED_DIRS or path.name in SKIPPED_FILES:
                continue
            info = zipfile.ZipInfo(f'{NAME}/{relative.as_posix()}', date_time=(2026, 11, 21, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, path.read_bytes(), compresslevel=9)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    manifest = {
        'world': NAME, 'cfs': VERSION, 'routes': {key: value['name'] for key, value in config['routes'].items()},
        'sections': len(config['sections']), 'patterns': sorted(config['patterns']), 'single_tracks': sorted(config['singleTracks']),
        'refuges': len(config['refuges']), 'verification': proof['report'], 'zip_bytes': output.stat().st_size, 'sha256': digest}
    (ROOT / 'worlds' / f'manifest-dispatch-{VERSION}.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    sums = ROOT / 'worlds' / 'SHA256SUMS'
    lines = [line for line in sums.read_text().splitlines() if not line.endswith(output.name)]
    sums.write_text('\n'.join(lines + [f'{digest}  {output.name}']) + '\n')
    print(output, output.stat().st_size, digest)


if __name__ == '__main__':
    main()
