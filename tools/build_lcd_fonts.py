"""Builds the Japanese fonts bundled with the LCD screens.

The screen embeds its fonts because the native LCD renderer otherwise falls back to whatever CJK system font it
finds first, which on many systems draws Chinese glyph forms. Noto Sans JP (SIL OFL 1.1) is instanced at Bold and
cut down to ASCII, Latin-1, a few typographic marks and JIS X 0208 so the bundled HTML stays under its 4 MiB limit.
Characters outside the subset still fall back to system fonts.

Source: https://raw.githubusercontent.com/google/fonts/main/ofl/notosansjp/NotoSansJP%5Bwght%5D.ttf
(SHA-256 c2f3b4d463500a2ddcd3849cded1fceeb9fd6d1c32e6cbecd568453ba50fc68f, fetched 2026-11-17).

    pip install fonttools
    python3 tools/build_lcd_fonts.py <NotoSansJP[wght].ttf>

The JRW-LOGO type logo font next to the output is the author's original file and must not be rebuilt or subset here:
its licence (RFFL) allows redistributing it unchanged but restricts modified versions.
"""
import hashlib
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SOURCE_SHA256 = 'c2f3b4d463500a2ddcd3849cded1fceeb9fd6d1c32e6cbecd568453ba50fc68f'
ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'web/screens/shared/fonts/noto-sans-jp-bold.ttf'


def jis_x_0208():
    characters = set()
    for first in range(0xA1, 0xFF):
        for second in range(0xA1, 0xFF):
            try:
                characters.add(bytes([first, second]).decode('euc_jp'))
            except UnicodeDecodeError:
                pass
    return characters


def characters():
    result = {chr(code) for code in range(0x20, 0x7F)} | {chr(code) for code in range(0xA0, 0x180)}
    result |= set('‐–—―‘’“”…‥〜～・ー々〆ヵヶ・①②③④⑤⑥⑦⑧⑨⑩')
    result |= jis_x_0208()
    return result


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    source = Path(sys.argv[1])
    digest = hashlib.sha256(source.read_bytes()).hexdigest()
    if digest != SOURCE_SHA256:
        print(f'warning: source SHA-256 {digest} differs from the recorded {SOURCE_SHA256}', file=sys.stderr)
    font = instancer.instantiateVariableFont(TTFont(source), {'wght': 700})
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
    print(f'{OUTPUT}: {OUTPUT.stat().st_size} bytes, '
          f'{len(font.getGlyphOrder())} glyphs')


if __name__ == '__main__':
    main()
