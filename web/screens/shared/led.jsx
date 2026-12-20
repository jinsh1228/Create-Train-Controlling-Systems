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
  return <svg class="dots" width={width} height={height} viewBox={`0 0 ${width} ${height}`}>
    <defs>
      <pattern id={id} width={DOT} height={DOT} patternUnits="userSpaceOnUse">
        <path fill={color} fill-rule="evenodd"
          d={`M0 0H${DOT}V${DOT}H0Z M${DOT / 2} ${DOT / 8}a${R} ${R} 0 1 0 0 ${2 * R}a${R} ${R} 0 1 0 0 ${-2 * R}Z`} />
      </pattern>
    </defs>
    <rect width={width} height={height} fill={`url(#${id})`} />
  </svg>;
}

// A glyph path is in a 16 px em, with an independent horizontal advance.
// Use the actual character keys, including supplementary Unicode characters.
export function glyphRun(text, { data, station }, width, size) {
  const glyphs = station?.ledGlyphs;
  if (data.fonts?.rows || !glyphs || !text || width <= 0 || size <= 0) return null;
  let advance = 0;
  const paths = [];
  for (const char of text) {
    const glyph = glyphs[char] ?? (char === ' ' ? [8, ''] : char === '　' ? [16, ''] : null);
    if (!Array.isArray(glyph) || !Number.isFinite(glyph[0]) || glyph[0] <= 0 || typeof glyph[1] !== 'string') return null;
    if (glyph[1]) paths.push({ x: advance, d: glyph[1] });
    advance += glyph[0];
  }
  return { advance, paths, width: Math.min(width, advance * size / 16) };
}

/** A glyph run at a fixed height, condensed horizontally to fit its column. */
export function PixelText({ text, width, size, color, alternateColor, children }) {
  const run = glyphRun(text, useLcd(), width, size);
  if (!run) return children ?? text;
  const svg = (fill, cls) => <svg class={cls} width={run.width} height={size} viewBox={`0 0 ${run.advance} 16`}
    preserveAspectRatio="none" style={{ flexShrink: 0, verticalAlign: 'middle' }}>
    {run.paths.map(({ x, d }) => <path key={x} fill={fill} d={d} transform={`translate(${x} 0)`} />)}
  </svg>;
  // Blitz rasterises each SVG as one image. Animate the overlay outside the SVG.
  if (!alternateColor) return svg(color, 'pixel-text');
  return <div style={{ position: 'relative', width: run.width, height: size }}>
    {svg(color, 'pixel-text')}
    <div class="alternate-glyphs">{svg(alternateColor, 'pixel-text')}</div>
  </div>;
}

/** When Java has only glyphs to send, the original station data was null. */
export const boardStation = station => station?.ledOnly === true ? null : station;
