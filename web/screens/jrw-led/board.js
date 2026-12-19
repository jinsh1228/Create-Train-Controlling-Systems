import { LED, ledColor, stripOf } from '../shared/jre-board.js';

// Presentation of the JR West style LED departure board. Departures come from Railways Navigator through
// departures/board.js; the line symbol, through-line symbols and direction are the board's signage.

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

function saturated(css) {
  const match = /^#([0-9a-f]{6})/i.exec(text(css) ?? '');
  if (!match) return false;
  const value = parseInt(match[1], 16);
  const channels = [(value >> 16) & 255, (value >> 8) & 255, value & 255];
  return Math.max(...channels) - Math.min(...channels) >= 31;
}

/**
 * The LED colour of a train type: Navigator's type colour on the three LED colours, or, for a grey or missing one, green
 * for local trains and orange for the others, as JR West boards show them.
 */
export function typeColor(row) {
  // the LED colour set on the type in the dispatch plans, else the one nearest its colour
  if (row.serviceLedColor) return ledColor(row.serviceLedColor);
  if (row.serviceColorSet || saturated(row.serviceColor)) return ledColor(row.serviceColor);
  return row.service === '普通' || row.service === '各駅停車' ? LED.green : LED.orange;
}

/**
 * What the destination column shows. A train that comes back to this station (a loop service) shows the direction its
 * schedule signs, or else its next stops, with a small 方面, as 「西九条・新今宮 方面」.
 */
export function destinationOf(row, here) {
  const loop = text(here) && row.destination === here;
  if (loop && (row.direction || row.via.length)) return { name: row.direction ?? row.via.slice(0, 2).join('・'), direction: true };
  return { name: row.destination, direction: false };
}

const minutes = time => {
  const match = /^(\d{1,2}):(\d{2})$/.exec(text(time) ?? '');
  return match ? Number(match[1]) * 60 + Number(match[2]) : null;
};

/** The delay column: 「運休」 for a cancelled train, 「約N分」 for a delayed one, else empty. */
export function delayOf(row) {
  if (row.state === 'cancelled') return '運休';
  if (row.state !== 'delayed' || !row.scheduled) return '';
  const late = minutes(row.time), planned = minutes(row.scheduled);
  if (late == null || planned == null) return '';
  const delay = (late - planned + 1440) % 1440;
  return delay > 0 && delay < 720 ? `約${delay}分` : '';
}

/**
 * How the board fills a display of `width`×`height` CSS px. `part` is the settings' `part`: `sign` shows only the
 * header and column titles, meant to be printed on the mount, scaled up to fill the display; `led` shows only the LED
 * panel; anything else shows the whole board. `layoutWidth` is the width the shown parts are laid out in before
 * `scale`, so the column titles of a printed header line up with the LED columns of a display of the same width.
 */
export function layoutOf(part, width, height, heading) {
  if (part === 'sign') {
    const scale = height / heading;
    return { part, scale, layoutWidth: width / scale, ledHeight: 0 };
  }
  if (part === 'led') return { part, scale: 1, layoutWidth: width, ledHeight: height - 12 };
  return { part: 'all', scale: 1, layoutWidth: width, ledHeight: height - heading - 6 };
}

/**
 * The bottom LED line: the nearest `count` stations before this one, farthest first, then 当駅. `lit` is the box the
 * first train stands at, or the arrow it is running along (a half slot), counted from the left.
 */
export function approachLine(rows, count = 2) {
  const nearby = rows.filter(row => row.approach?.position != null && row.approach.position <= count);
  const strip = stripOf(nearby.length ? nearby : rows);
  const stations = strip.stations.slice(-count);
  const offset = strip.stations.length - stations.length;
  const train = strip.trains.find(item => item.slot >= offset);
  return { stations, lit: train ? train.slot - offset : null };
}

/** Keep every arrow midway between its two actual station boxes. */
export function approachGeometry(width, count) {
  const inset = Math.min(8, width * .05);
  const cell = (width - 2 * inset) / count;
  const arrow = Math.min(30, cell / 3);
  const box = Math.min(110, cell - arrow - Math.min(10, cell / 6));
  return Array.from({ length: count }, (_, index) => ({
    x: inset + (index + .5) * cell - box / 2,
    box,
    arrow,
    arrowX: inset + (index + 1) * cell - arrow / 2,
  }));
}

/**
 * The notice a row shows in place of its delay, as JR West boards show it in the train name column: 'arriving'
 * ("電車がまいります") on the train's last stretch in, then 'standing' ("停車中") while it stands at the platform, and
 * 'leaving' ("まもなく発車") while its departure melody and broadcast play; the same moments as the Nankai board's notices.
 */
export function noticeOf(row) {
  if (!row || row.state === 'cancelled') return null;
  return row.leaving ? 'leaving' : row.standing ? 'standing' : row.arriving ? 'arriving' : null;
}
