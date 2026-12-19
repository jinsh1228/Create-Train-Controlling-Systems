import { lineFor } from '../keihin-tohoku/route.js';
import { hereName } from '../departures/board.js';

// Shared by the JR East style departure boards. Departures come from Railways Navigator (see departures/board.js);
// the platform's own line name, its English name and the direction text are signage an operator may set in the
// board's JSON: {"line": {"name", "en", "color", "letter"}, "direction", "directionEn", "stations": [...]}.

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

function rgb(css) {
  const match = /^#([0-9a-f]{6})(?:[0-9a-f]{2})?$/i.exec(text(css) ?? '');
  if (!match) return null;
  const value = parseInt(match[1], 16);
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}

/** The three colours of a JR East LED board. */
export const LED = { orange: '#ff9a1a', green: '#3dff4a', red: '#ff3030' };

/** The nearest LED colour to a CSS colour: reds stay red, oranges and yellows orange, everything else green. */
export function ledColor(css) {
  const color = rgb(css);
  if (!color) return LED.orange;
  const [r, g, b] = color.map(value => value / 255);
  const max = Math.max(r, g, b), min = Math.min(r, g, b);
  if (max - min < 0.12) return LED.orange;
  let hue = max === r ? ((g - b) / (max - min)) % 6 : max === g ? (b - r) / (max - min) + 2 : (r - g) / (max - min) + 4;
  hue = (hue * 60 + 360) % 360;
  if (hue < 12 || hue >= 330) return LED.red;
  return hue < 70 ? LED.orange : LED.green;
}

/** Up to `count` names spread over a list, always keeping the last. */
function spread(names, count) {
  if (names.length <= count) return names;
  const result = [];
  for (let index = 1; index <= count; index++) result.push(names[Math.round(index * names.length / count) - 1]);
  return [...new Set(result)];
}

/**
 * The direction line, "川崎・横浜・大船方面". Set by the operator, else the direction the first departure's schedule
 * signs, else taken from that departure's later stops and destination. `english` gives a station's English name or null; the English line is built only when every name has one.
 */
export function directionOf(data = {}, rows = [], count = 4, english = () => null) {
  const ja = text(data.direction);
  if (ja) return { ja, en: text(data.directionEn) };
  const first = rows[0];
  if (!first || (!first.direction && first.destination === '—')) return { ja: null, en: text(data.directionEn) };
  const names = first.direction ? first.direction.split(/[・、,]/).map(text).filter(Boolean)
    : spread([...new Set([...first.via, first.destination])], count);
  const en = names.map(english);
  return { ja: `${names.join('・')}方面`, en: text(data.directionEn) ?? (en.every(Boolean) ? `for ${en.join(', ')}` : null) };
}

/**
 * The platform's line shown in the board header. The operator's `line` wins; otherwise the first departure's Navigator
 * line, or the station name when Navigator knows no line.
 */
export function headerLine(data = {}, rows = [], station = null) {
  const own = data.line ?? {};
  const first = rows.find(row => row.line)?.line;
  return {
    name: text(own.name) ?? first?.name ?? hereName(data, station) ?? '発車案内',
    en: text(own.en),
    // A line the operator named keeps its own colour rather than that of the trains' Navigator line.
    color: text(own.color) ?? (text(own.name) ? null : first?.color ?? null),
    letter: text(own.letter),
  };
}

/** Line names of departures that differ from the platform's line, for "（湘南新宿ライン）（上野東京ライン）". */
export function throughLines(rows, header) {
  return [...new Set(rows.map(row => row.line?.name).filter(name => name && name !== header.name))];
}

const key = value => String(value ?? '').normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
  .replace(/[\s\-_・･駅*]/g, '');

/**
 * A station's English name and number. The board's own station list (`stations: [{name, en, number}]`, set in the
 * designer) comes first; a station it does not list is looked up in the Keihin-Tohoku stations (JK01-JK47). The
 * number carries the board's line symbol and is shown only when both are known. Null for a station neither knows.
 * `names` is the board's `stationNames`: the English name entered at the station block comes after the board's own
 * list and before the Keihin-Tohoku one.
 */
export function numberingOf(data, name, names = null) {
  if (!text(name)) return null;
  const spelled = text(names?.[name]?.en);
  const own = Array.isArray(data?.stations)
    ? data.stations.find(station => text(station?.name) && (key(station.name) === key(name) || (text(station.en) && key(station.en) === key(name))))
    : null;
  if (own) {
    const letter = text(data.line?.letter), number = text(own.number == null ? null : String(own.number));
    return { letter: letter && number ? letter : null, number: letter && number ? number : null, en: text(own.en) ?? spelled };
  }
  const line = lineFor({});
  const station = line.find(name);
  if (station?.index != null) return { letter: line.letter, number: station.number, en: spelled ?? station.en };
  return spelled ? { letter: null, number: null, en: spelled } : null;
}

const SERVICE_EN = { 各駅停車: 'Local', 普通: 'Local', 快速: 'Rapid', 通勤快速: 'Commuter Rapid', 特別快速: 'Special Rapid',
  中央特快: 'Chūō Special Rapid', 急行: 'Express', 特急: 'Limited Express' };

/** A train type's English name: the board's own list (`services: [{name, en}]`), then the built-in names, else null. */
export function serviceEnglish(data, name) {
  const own = Array.isArray(data?.services) ? data.services.find(service => key(service?.name) === key(name)) : null;
  return text(own?.en) ?? SERVICE_EN[name] ?? null;
}

/**
 * The train-position strip: the stations before this one along the first departure that has them, farthest first,
 * and every departure whose train Navigator places among them. `slot` counts from the left; this station is the last.
 */
export function stripOf(rows) {
  const lead = rows.find(row => row.approach);
  if (!lead) return { stations: [], trains: [] };
  const stations = [...lead.approach.stations].reverse();
  const key = lead.approach.stations.join('\n');
  const trains = rows
    .filter(row => row.approach?.position != null && row.approach.stations.join('\n') === key)
    .map(row => ({ key: row.key, slot: stations.length - row.approach.position, row }));
  return { stations, trains };
}
