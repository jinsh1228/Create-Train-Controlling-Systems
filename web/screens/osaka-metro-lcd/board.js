// Shared logic of the Osaka Metro (Chuo Line) style departure board, kept apart from the JSX so it can be tested.
// The notices, the approach strip and the station numbers come from the Nankai board's helpers.
export { approachOf, noticeOf, outOfService, stationOf } from '../nankai-lcd/board.js';

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

/** The line colour of the destination's number: the board's own (`line.color`), else the Chuo Line's green. */
export const lineColor = data => text(data?.line?.color)?.slice(0, 7) ?? '#0aa57e';

/** A station's reading in hiragana, from the spelling entered at the station block; null when none. */
export const kanaOf = (names, name) => text(names?.[name]?.kana);

/**
 * The hands of the analogue clock, in degrees clockwise from 12. The minute hand creeps with the seconds and the hour
 * hand with the minutes, as on the real face.
 */
export function handsOf(clock) {
  const hour = Number(clock?.hour) || 0, minute = Number(clock?.minute) || 0, second = Number(clock?.second) || 0;
  return { hour: ((hour % 12) + minute / 60) * 30, minute: (minute + second / 60) * 6 };
}

/** The train rushing at the platform: the width of its face and where its feet stand in each of the six frames (a second apart), in 1/100 of the picture. */
export const APPROACH_FRAMES = [
  { width: 14, bottom: 73, tunnel: true }, { width: 22, bottom: 78, tunnel: true }, { width: 32, bottom: 80, tunnel: true },
  { width: 42, bottom: 80, tunnel: true }, { width: 62, bottom: 84, tunnel: false }, { width: 90, bottom: 99, tunnel: false },
];

/**
 * What runs along the bottom of a board that has no notice up, built from the first train: that it is cancelled or
 * late, else the stops it makes. Null when there is nothing to say.
 */
export function messageOf(row, stops) {
  if (!row) return null;
  if (row.state === 'cancelled') return `ご案内：${row.destination}ゆきの電車は、運転を見合わせております。`;
  if (row.state === 'delayed') return `ご案内：${row.destination}ゆきの電車は、遅れております。お急ぎのところ、ご迷惑をおかけします。`;
  if (!stops?.ja) return null;
  return `この電車は、${stops.ja.split('・').join('、')}に停まります。`;
}

/**
 * The strip under the destination when no notice is up: "次の電車" and then the stations the first train still has to
 * pass, this station last. Each slot is a station; `at` is where the train is (an integer: in that station, a half:
 * between it and the next). `here` is this station's own slot.
 */
export function stripOf(approach, here) {
  if (!approach) return null;
  return { slots: [...approach.stations, { ...here, here: true }], at: approach.at };
}

/** What the strip shows between two stations: the arrow, or the train when it is on that stretch. */
export const onStretch = (strip, index) => strip.at != null && strip.at === index - 0.5;
