// Layout and labels of the JR East LED board with a printed platform header (after the boards at Tokyo station).
// Sizes are CSS px of the board measured from a photo: the housing is 756 wide with an 80 tall header, the LED panel
// inside it 632 wide with 48 px rows.

export const HEADER = { width: 756, height: 80 };
export const LED_WIDTH = 632;
export const ROW = 48;
/** The housing around the LED panel when the whole board is one display: left, right and bottom. */
export const FRAME = { left: 80, right: 44, bottom: 12 };
/** A panel a few px short of whole rows still takes them; the rows are clipped at the panel's edge. */
const SLACK = 4;
const rowsIn = height => Math.max(1, Math.floor((height + SLACK) / ROW));

/**
 * How the board is laid out on a display `width` x `height` CSS px. Everything is laid out at the photo's size and
 * scaled by `scale`. `sign` is the header alone (printed on the mount) scaled to the display's height; `led` is the LED
 * panel alone scaled to its width; otherwise the whole board is scaled to the width and the LED panel takes the rest.
 * A whole board on a display too wide for one LED row is scaled to the height instead and centred by `left`.
 */
export function layoutOf(part, width, height) {
  if (part === 'sign') {
    const scale = height / HEADER.height;
    return { part, scale, width: width / scale, height: HEADER.height, rows: 0 };
  }
  if (part === 'led') {
    const scale = width / LED_WIDTH;
    return { part, scale, width: LED_WIDTH, height: height / scale, rows: rowsIn(height / scale) };
  }
  const scale = Math.min(width / HEADER.width, height / (HEADER.height + ROW + FRAME.bottom));
  const ledHeight = height / scale - HEADER.height - FRAME.bottom;
  return { part: 'all', scale, left: (width - HEADER.width * scale) / 2, width: HEADER.width, height: height / scale, ledHeight,
    rows: rowsIn(ledHeight) };
}

/** How many full-width characters `label` spans: Latin letters, digits and colons are about 0.55 of one. */
export function ems(label) {
  return [...label].reduce((sum, ch) => sum + (ch <= 'ÿ' ? 0.55 : 1), 0);
}

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

/**
 * The type column: the train type, then the train's name when it ends in 号 like 「ときわ64号」. Create's default and
 * other names are left out so 「普通」 stays alone.
 */
export function kindOf(row) {
  const service = row.service === '—' ? '' : row.service;
  const name = text(row.name);
  return `${service}${name && name.endsWith('号') ? name : ''}`;
}

/** The platform number: the signage's own, else the first departure's platform from Navigator without 「番線」. */
export function platformOf(data, rows) {
  const own = text(data?.platform);
  if (own) return own;
  const platform = text(rows[0]?.platform);
  return platform && platform !== '—' ? platform.replace(/番線$/, '') : '';
}

/** The English direction split at each 「/」 onto its own line, the slash starting the next line. */
export function englishLines(en) {
  if (!text(en)) return [];
  return en.trim().split(/\s*\/\s*/).filter(Boolean).map((line, index) => (index ? `/ ${line}` : line));
}
