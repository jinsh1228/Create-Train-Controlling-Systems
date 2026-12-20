import { useLcd } from '@trainlcd/sdk';

// LED panel helpers shared by the bundled LED departure boards.

// LED dot pitch in CSS px; each dot is 0.88 of it across, so a board keeps its brightness when drawn at 1x. Larger dots
// read as LEDs from further away but leave fewer dots for each character.
export const DOT = 2;
const R = DOT * 0.44;

/** Narrows text to `width` at a fixed height, as LED boards draw long labels with condensed glyphs. */
export const condense = (text, width, size) => Math.min(1, width / Math.max(1, [...text].length * size));

/**
 * Black over the panel with a round hole in every DOT px cell, drawn over the text. Blitz tiles neither radial
 * gradients nor background images, so the dots are an SVG pattern. `id` keeps patterns apart within one page.
 */
export function Dots({ width, height, color = '#050505', id = 'led' }) {
  // Cover complete cells; the panel clips the last cell at its edge.
  width = Math.max(0, Math.ceil(width / DOT) * DOT);
  height = Math.max(0, Math.ceil(height / DOT) * DOT);
  return <svg class="dots" width={width} height={height} viewBox={`0 0 ${width} ${height}`}>
    <defs>
      <pattern id={id} width={DOT} height={DOT} patternUnits="userSpaceOnUse">
        <path fill={color} fill-rule="evenodd"
          d={`M0 0H${DOT}V${DOT}H0Z M${DOT / 2} ${DOT / 2 - R}a${R} ${R} 0 1 0 0 ${2 * R}a${R} ${R} 0 1 0 0 ${-2 * R}Z`} />
      </pattern>
    </defs>
    <rect width={width} height={height} fill={`url(#${id})`} />
  </svg>;
}

// LedGlyphs.java encodes each lit horizontal run as a closed rectangle in a 16 px em.
const rectangle = /M(\d+) (\d+)h(\d+)v(\d+)h-\d+z/g;
export const snap = value => Math.round(value / DOT) * DOT;

// Map both edges to grid lines. A stroke that would disappear occupies its nearest dot.
function quantize(start, end, scale, limit) {
  const first = Math.max(0, Math.min(limit - 1, Math.round(start * scale)));
  return [first, Math.min(limit, Math.max(first + 1, Math.round(end * scale)))];
}

export function glyphRun(text, { data, station }, width, size) {
  const glyphs = station?.ledGlyphs;
  const columns = Math.floor(width / DOT);
  const rows = Math.round(size / DOT);
  if (data.fonts?.rows || !glyphs || !text || columns < 1 || rows < 1) return null;
  let advance = 0;
  const rectangles = [];
  for (const char of text) {
    const glyph = glyphs[char] ?? (char === ' ' ? [8, ''] : char === '　' ? [16, ''] : null);
    if (!Array.isArray(glyph) || !Number.isInteger(glyph[0]) || glyph[0] <= 0 || typeof glyph[1] !== 'string') return null;
    let consumed = 0;
    for (const match of glyph[1].matchAll(rectangle)) {
      if (match.index !== consumed) return null;
      const [x, y, w, h] = match.slice(1).map(Number);
      rectangles.push([advance + x, y, w, h]);
      consumed += match[0].length;
    }
    if (consumed !== glyph[1].length) return null;
    advance += glyph[0];
  }
  const dots = Math.min(columns, Math.max(1, Math.round(advance * rows / 16)));
  const path = rectangles.map(([x, y, w, h]) => {
    const [left, right] = quantize(x, x + w, dots / advance, dots);
    const [top, bottom] = quantize(y, y + h, rows / 16, rows);
    return `M${left * DOT} ${top * DOT}H${right * DOT}V${bottom * DOT}H${left * DOT}Z`;
  }).join('');
  return { advance, path, width: dots * DOT, height: rows * DOT };
}

/** Position relative to the parent, using the panel's dot origin for both axes. */
export function glyphPosition(run, { x, y, width, height, align = 'center', inset = 0 }) {
  const left = align === 'left' ? inset : align === 'right' ? width - run.width - inset : (width - run.width) / 2;
  return { left: snap(x + left) - x, top: snap(y + (height - run.height) / 2) - y };
}

/** The SVG is already in CSS pixels, so its edges need no scaling. */
export function PixelText({ text, width, size, color, alternateColor, box, children }) {
  const run = glyphRun(text, useLcd(), width, size);
  if (!run) return children ?? text;
  const position = glyphPosition(run, box);
  const svg = fill => <svg class="pixel-text" width={run.width} height={run.height} viewBox={`0 0 ${run.width} ${run.height}`}
    style={{ display: 'block' }}>
    <path fill={fill} d={run.path} />
  </svg>;
  // Blitz rasterises each SVG as one image. Animate the overlay outside the SVG.
  return <div class="pixel-run" style={{ position: 'absolute', ...position, width: run.width, height: run.height }}>
    {svg(color)}
    {alternateColor && <div class="alternate-glyphs">{svg(alternateColor)}</div>}
  </div>;
}

/** When Java has only glyphs to send, the original station data was null. */
export const boardStation = station => station?.ledOnly === true ? null : station;
