// Colour helpers shared by the boards.

/** `#rrggbb` or `#rrggbbaa` as [r, g, b] (0–255), else null. */
export function rgbOf(css) {
  const match = /^#([0-9a-f]{6})(?:[0-9a-f]{2})?$/i.exec(typeof css === 'string' ? css.trim() : '');
  if (!match) return null;
  const value = parseInt(match[1], 16);
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}

/**
 * Black or white text, whichever reads better on the CSS colour: black from a relative luminance of 0.179 up (where
 * the two contrast ratios meet), white below it or for an unreadable colour.
 */
export function ink(css) {
  const color = rgbOf(css);
  if (!color) return '#fff';
  const [r, g, b] = color.map(value => {
    const c = value / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b > 0.179 ? '#000' : '#fff';
}
