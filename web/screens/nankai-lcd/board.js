// Shared logic of the Nankai style full-colour departure board, kept apart from the JSX so it can be tested.

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);
const key = value => String(value ?? '').normalize('NFKD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
  .replace(/[\s\-_・･駅*]/g, '');

/** Built-in English names and band colours of the train types Nankai signs. */
const SERVICES = {
  普通: ['Local', '#4f86c6'], 各停: ['Local', '#4f86c6'], 各駅停車: ['Local', '#4f86c6'],
  準急: ['Semi-Express', '#2f9a5a'], 区間急行: ['Sub Express', '#1f9a4a'], 区急: ['Sub Express', '#1f9a4a'],
  急行: ['Express', '#e8780c'], 空港急行: ['Airport Express', '#e8a400'], 快速急行: ['Rapid Express', '#e8a400'],
  特急: ['Ltd. Exp.', '#d61f3c'], 快速: ['Rapid', '#e8780c'],
};

function rgb(css) {
  const match = /^#([0-9a-f]{6})(?:[0-9a-f]{2})?$/i.exec(text(css) ?? '');
  if (!match) return null;
  const value = parseInt(match[1], 16);
  return [(value >> 16) & 255, (value >> 8) & 255, value & 255];
}

/**
 * The band colour under a departure: Navigator's type colour unless it is white, grey or missing (it could not carry
 * white text), then the built-in colour of the type, then the local blue.
 */
export function bandColor(service, css, set = false) {
  const color = rgb(css);
  if (color) {
    const max = Math.max(...color), min = Math.min(...color);
    // a colour set on the type in the dispatch plans is used as set; its text turns black or white to suit (bandInk)
    if (set || (max - min > 40 && max > 70)) return `#${color.map(value => value.toString(16).padStart(2, '0')).join('')}`;
  }
  return SERVICES[service]?.[1] ?? '#4f86c6';
}

/** A type's English name: the board's own list (`services: [{name, en}]`), then the built-in names, else null. */
export function serviceEnglish(data, name) {
  const own = Array.isArray(data?.services) ? data.services.find(service => key(service?.name) === key(name)) : null;
  return text(own?.en) ?? SERVICES[name]?.[0] ?? null;
}

/**
 * A station's English name and number, as "WAKAYAMASHI" and "NK45": the board's station list first, then the English
 * entered at the station block. The number needs the board's line symbol. Null fields when unknown.
 */
export function stationOf(data, name, names = null) {
  const own = Array.isArray(data?.stations)
    ? data.stations.find(station => text(station?.name) && (key(station.name) === key(name) || (text(station.en) && key(station.en) === key(name))))
    : null;
  const letter = text(data?.line?.letter), number = own?.number == null ? null : text(String(own.number));
  const en = text(own?.en) ?? text(names?.[name]?.en);
  // A number with its own letters ("SB06", another line's station) is shown as it is.
  const code = number && /[a-z]/i.test(number) ? number.toUpperCase() : letter && number ? `${letter}${number}` : null;
  return { en: en ? en.toUpperCase() : null, plain: en, number: code };
}

/** "Ltd. Exp. for WAKAYAMASHI (NK45)": the English line in a departure's band. */
export function bandText(data, row, names = null) {
  const service = row.service === '—' ? '' : row.service;
  const english = serviceEnglish(data, service) ?? service;
  const station = stationOf(data, row.destination, names);
  const destination = station.en ?? row.destination;
  return `${english} for ${destination}${station.number ? ` (${station.number})` : ''}`.trim();
}

/** The stops after this one, in Japanese and in English with numbers ("SAKAI (NK11)"), for the first departure. */
export function stopsOf(data, row, names = null) {
  const stops = [...row.via];
  if (row.destination !== '—' && stops[stops.length - 1] !== row.destination) stops.push(row.destination);
  const en = stops.map(name => {
    const station = stationOf(data, name, names);
    return station.en ? `${station.en}${station.number ? `(${station.number})` : ''}` : null;
  });
  return { ja: stops.join('・'), en: en.every(Boolean) ? en.join(' · ') : null };
}

/**
 * The direction plate beside the display, one destination a line: "和歌山市方面" over "for WAKAYAMASHI". Set by the
 * operator (`direction`, `directionEn`, split at "・" and ","), else the first two destinations on the board.
 */
export function directionsOf(data, rows, names = null) {
  const own = text(data?.direction);
  const ja = own ? own.replace(/方面$/, '').split(/[・、]/).map(text).filter(Boolean)
    : [...new Set(rows.map(row => row.destination).filter(name => name !== '—'))].slice(0, 2);
  const ownEn = text(data?.directionEn)?.replace(/^for\s+/i, '').split(/\s*[,/、]\s*/).map(text).filter(Boolean) ?? [];
  return ja.slice(0, 3).map((name, index) => ({
    ja: `${name}方面`,
    en: ownEn[index] ? `for ${ownEn[index].toUpperCase()}` : (stationOf(data, name, names).en ? `for ${stationOf(data, name, names).en}` : null),
  }));
}

/** A named train's name without its number, "サザン12号" → "サザン"; null unless the name ends with 号. */
export function trainName(name) {
  const match = /^(.+?)\s*[0-9０-９]*号$/.exec(text(name) ?? '');
  return match ? match[1] : null;
}

/** The label over a departure's time: 先発 in red, 次発 in green, 次々発 in white, as Nankai signs them. */
export function orderOf(index) {
  return [{ ja: '先発', en: '1st Dep.', color: '#ff3b30' }, { ja: '次発', en: '2nd Dep.', color: '#3ddc5a' },
    { ja: '次々発', en: '3rd Dep.', color: '#ffffff' }][index] ?? null;
}

/** 回送 trains show only "回　送" over "Out of Service". */
export const outOfService = service => service === '回送';

/**
 * The notice under the first departure, from where its train is: 'arriving' ("まもなく電車が到着します", orange) from
 * when it leaves the station before (or passes the last train detector on the way) until it stops, then 'leaving'
 * ("まもなく発車します") while its departure melody and broadcast play (all the time it stands there when the station
 * has none, as the server says in `leaving`); else null.
 */
export function noticeOf(station) {
  const first = Array.isArray(station?.entries) ? station.entries[0] : null;
  if (!first || first.cancelled) return null;
  return first.leaving ? 'leaving' : first.arriving ? 'arriving' : null;
}

/**
 * The approach strip under the first departure, "和歌山市 ⇒ 紀ノ川 ⇒ 当駅": the stations before this one, farthest
 * first, then this station. `at` is the box (an integer slot) or the arrow (slot + 0.5, between two boxes) where the
 * train is; this station is the last slot. Null when Navigator gives no approach.
 */
export function approachOf(data, row, names = null) {
  if (!row?.approach) return null;
  const stations = [...row.approach.stations].reverse().map(name => ({ ja: name, ...stationOf(data, name, names) }));
  const count = stations.length;
  const position = row.approach.position;
  return { stations, at: position == null ? null : count - position };
}

/** How many departures fit below the header, after the first train's stops and any strip or leaving notice. */
export function countOf(height, header, block, extra) {
  return Math.max(1, Math.min(8, 1 + Math.floor((height - header - extra - block) / block)));
}

/** Rows on the concourse board: the designer's setting (4 to 20), else 8 on a 2:1 panel and in proportion on taller ones. */
export function rowsOf(data, height) {
  const own = data?.rows;
  if (Number.isInteger(own) && own >= 4 && own <= 20) return own;
  return Math.max(4, Math.min(20, Math.round(8 * height / 256)));
}

const LOCALS = new Set(['普通', '各停', '各駅停車']);

/** A concourse row's remarks: the stops in both languages, or that a local calls everywhere, or nothing for 回送. */
export function remarksOf(data, row, names = null) {
  const service = row.service === '—' ? '' : row.service;
  if (outOfService(service)) return { ja: 'ご乗車になれません', en: 'Not in service.', plain: true };
  if (LOCALS.has(service)) return { ja: '各駅に停車します', en: 'Stops at every station.', plain: true };
  return stopsOf(data, row, names);
}
