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
