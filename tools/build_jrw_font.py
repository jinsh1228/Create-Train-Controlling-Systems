"""Builds the thin Japanese font of the JR West style LED departure board (web/screens/jrw-led).

JR West LED boards draw their characters in single-dot strokes, far thinner than the Noto Sans JP Bold the other
bundled screens embed. This instances Noto Sans JP (SIL OFL 1.1) at the regular weight and cuts it down to the same
ASCII, Latin-1, typographic marks and JIS X 0208 subset as CFS's tools/build_lcd_fonts.py, so the board's HTML stays
under the renderer's 4 MiB limit. The board embeds only this font.

Source: https://raw.githubusercontent.com/google/fonts/main/ofl/notosansjp/NotoSansJP%5Bwght%5D.ttf
(SHA-256 c2f3b4d463500a2ddcd3849cded1fceeb9fd6d1c32e6cbecd568453ba50fc68f, fetched 2026-12-18).

    pip install fonttools
    python3 tools/build_jrw_font.py <NotoSansJP[wght].ttf> [weight, default 400]
"""
import hashlib
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SOURCE_SHA256 = 'c2f3b4d463500a2ddcd3849cded1fceeb9fd6d1c32e6cbecd568453ba50fc68f'
OUTPUT = Path(__file__).resolve().parents[1] / 'web/screens/jrw-led/fonts/noto-sans-jp-regular.ttf'


def characters():
    result = {chr(code) for code in range(0x20, 0x7F)} | {chr(code) for code in range(0xA0, 0x180)}
    result |= set('‐–—―‘’“”…‥〜～・ー々〆ヵヶ・①②③④⑤⑥⑦⑧⑨⑩')
    for first in range(0xA1, 0xFF):
        for second in range(0xA1, 0xFF):
            try:
                result.add(bytes([first, second]).decode('euc_jp'))
            except UnicodeDecodeError:
                pass
    return result


def main():
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    source = Path(sys.argv[1])
    if hashlib.sha256(source.read_bytes()).hexdigest() != SOURCE_SHA256:
        print('warning: source SHA-256 differs from the recorded one', file=sys.stderr)
    font = instancer.instantiateVariableFont(TTFont(source), {'wght': int(sys.argv[2]) if len(sys.argv) == 3 else 400})
    options = subset.Options()
    options.layout_features = ['kern', 'palt', 'vert', 'vrt2', 'liga']
    options.name_IDs = ['*']
    options.name_languages = ['*']
    options.notdef_outline = True
    options.hinting = False
    options.drop_tables += ['DSIG']
    subsetter = subset.Subsetter(options)
    subsetter.populate(text=''.join(sorted(characters())))
    subsetter.subset(font)
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    font.save(OUTPUT)
    print(f'{OUTPUT}: {OUTPUT.stat().st_size} bytes')


if __name__ == '__main__':
    main()
