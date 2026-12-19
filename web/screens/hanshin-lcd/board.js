// Shared logic of the Hanshin style full-colour departure board, kept apart from the JSX so it can be tested.
import { ink } from '../shared/color.js';
import { stationOf } from '../nankai-lcd/board.js';

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);
const key = value => String(value ?? '').normalize('NFKD').toLowerCase().replace(/[\s\-_・･.]/g, '');

/** Built-in English names and box colours of the train types Hanshin signs; `light` boxes are white with blue text. */
const SERVICES = {
  普通: ['LOCAL', '#1d3fd1'], 各停: ['LOCAL', '#1d3fd1'], 山陽普通: ['LOCAL', '#ffffff', true],
  準急: ['SEMI-EXP.', '#1f9a4a'], 区間急行: ['SUB.EXP.', '#1f9a4a'], 急行: ['EXPRESS', '#e39a12'],
  快速急行: ['RPD.EXP.', '#3aa6e8'], 快速: ['RAPID', '#e39a12'], 特急: ['LTD.EXP.', '#dd2a24'],
  直通特急: ['LTD.EXP.', '#dd2a24'], 区間特急: ['SEC.LTD.EXP.', '#dd2a24'], 回送: ['NOT IN SERVICE', '#5b5b66'],
};
const LOCALS = new Set(['普通', '各停', '各駅停車', '山陽普通']);

function rgb(css) {
  const match = /^#([0-9a-f]{6})(?:[0-9a-f]{2})?$/i.exec(text(css) ?? '');
  if (!match) return null;
  const value = parseInt(match[1], 16);
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}

/**
 * A type's box: Navigator's type colour unless it is white, grey or missing (it could not carry white text), then the
 * built-in colour, then local blue. `light` boxes (山陽普通) are white with the text in blue. `en` is the board's own
 * English name (`services: [{name, en}]`), then the built-in one, else null.
 */
export function serviceOf(data, name, css, set = false) {
  const own = Array.isArray(data?.services) ? data.services.find(service => key(service?.name) === key(name)) : null;
  const builtIn = SERVICES[name];
  const color = rgb(css);
  // a colour set on the type in the dispatch plans is used as set, with black or white characters to suit it
  const fixed = Boolean(set && color);
  const vivid = fixed || color && Math.max(...color) - Math.min(...color) > 40 && Math.max(...color) > 70;
  const light = !vivid && builtIn?.[2] === true;
  const shown = vivid ? `#${color.map(value => value.toString(16).padStart(2, '0')).join('')}` : builtIn?.[1] ?? '#1d3fd1';
  return {
    en: text(own?.en)?.toUpperCase() ?? builtIn?.[0] ?? null,
    color: shown,
    light,
    ink: fixed ? ink(shown) : null,
  };
}

/** Type names of up to two characters are spread over the box as the boards do: "普　通", "急　行". */
export const spread = name => ([...name].length === 2 ? [...name].join('　') : name);

/**
 * A destination's English name and number badge. The board's station list may give a full code as the number
 * ("SY43"), which is used as it is; otherwise the line symbol is put before it. `foreign` marks another line's code.
 */
export function destinationOf(data, name, names = null) {
  const station = stationOf(data, name, names);
  const own = Array.isArray(data?.stations) ? data.stations.find(entry => text(entry?.name) && key(entry.name) === key(name)) : null;
  const raw = own?.number == null ? null : text(String(own.number));
  const letter = text(data?.line?.letter);
  const code = raw && /[a-z]/i.test(raw) ? raw.toUpperCase() : station.number;
  const match = code ? /^([A-Z]+)\s*(\d+)$/.exec(code) : null;
  return {
    en: station.en,
    badge: match ? { letters: match[1], digits: match[2], foreign: Boolean(letter) && match[1] !== letter.toUpperCase() } : null,
  };
}

/** Minutes between two "HH:MM" clock times, wrapping at midnight; null unless both are times. */
export function minutesLate(scheduled, actual) {
  const parse = value => {
    const match = /^(\d{1,2}):(\d{2})/.exec(text(value) ?? '');
    return match ? Number(match[1]) * 60 + Number(match[2]) : null;
  };
  const a = parse(scheduled), b = parse(actual);
  if (a == null || b == null) return null;
  return (b - a + 1440) % 1440;
}

/** The box at the end of a row: "約5分遅れ / Delay 5min" for a late train, "運休 / Cancelled", else null. */
export function statusOf(row) {
  if (row.state === 'cancelled') return { ja: '運休', en: 'Cancelled' };
  if (row.state !== 'delayed') return null;
  const late = minutesLate(row.scheduled, row.time);
  return late ? { ja: `約${late}分遅れ`, en: `Delay ${late}min` } : { ja: '遅れ', en: 'Delayed' };
}

/** The note under a group's first train: every stop for a local, else the stops ("停車駅") up to its destination. */
export function noteOf(row) {
  const service = row.service === '—' ? '' : row.service;
  if (service === '回送') return null;
  if (LOCALS.has(service)) return { stops: null, text: '各駅に停車します' };
  const stops = [...row.via];
  if (!stops.length) return null;
  if (row.destination !== '—' && stops[stops.length - 1] !== row.destination) stops.push(row.destination);
  return { stops: stops.join('・'), text: null };
}

/**
 * The groups of platforms down the board, each with its direction plate. The board's platform signage lists the
 * platforms of each group, groups split at "/" and platforms at "・" or "," ("1・2/3"); its direction splits the same
 * way ("難波・大阪（梅田）方面／明石・姫路方面"). Without signage each platform with departures is a group, in order.
 * Every group keeps its own departures, first ones first.
 */
export function groupsOf(data, rows, limit = 2) {
  const split = value => (text(value) ?? '').split(/[/／]/).map(text).filter(Boolean);
  const platformOf = row => String(row.platform ?? '').replace(/番線$/, '');
  let groups = split(data?.platform).map(group => group.split(/[・,、]/).map(text).filter(Boolean));
  if (!groups.length) {
    const seen = [...new Set(rows.map(platformOf).filter(platform => platform && platform !== '—'))];
    seen.sort((a, b) => (parseFloat(a) || 0) - (parseFloat(b) || 0) || a.localeCompare(b));
    groups = seen.length ? seen.map(platform => [platform]) : [[]];
  }
  const directions = split(data?.direction);
  return groups.slice(0, limit).map((platforms, index) => {
    const own = platforms.length ? rows.filter(row => platforms.includes(platformOf(row))) : rows;
    const named = directions[index] ?? [...new Set(own.map(row => row.destination).filter(name => name !== '—'))].slice(0, 2).join('・');
    return { platforms, rows: own, direction: named ? directionColumns(named) : null };
  });
}

/**
 * The vertical direction plate, right column first: "難波・大阪（梅田）方面" → 難波 over 方面 on the right and 大阪(梅田)
 * on its left. Each place name is a column; 方面 closes the first.
 */
export function directionColumns(direction) {
  const names = direction.replace(/\s*方面$/, '').split(/[・、]/).map(text).filter(Boolean)
    .map(name => name.replace(/（/g, '(').replace(/）/g, ')'));
  return names.slice(0, 3);
}

/** The label above a departure's platform: 先発, 次発, 次々発. */
export const orderOf = index => ['先発', '次発', '次々発'][index] ?? null;

/** How many departures a group shows: the first with its note, then rows while they fit, two at least. */
export function rowsPerGroup(height, row, note) {
  return Math.max(2, Math.min(5, 1 + Math.floor((height - note - row) / row)));
}
