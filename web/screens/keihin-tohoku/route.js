// Default line: JK01 大船 → JK47 大宮. Names, readings and codes follow NextStation's KeihinTohoku-Negishi.xml.
const RAW = `大船|おおふな|Ōfuna|OFN
本郷台|ほんごうだい|Hongōdai
港南台|こうなんだい|Kōnandai
洋光台|ようこうだい|Yōkōdai
新杉田|しんすぎた|Shin-Sugita
磯子|いそご|Isogo
根岸|ねぎし|Negishi
山手|やまて|Yamate
石川町|いしかわちょう|Ishikawachō
関内|かんない|Kannai
桜木町|さくらぎちょう|Sakuragichō
横浜|よこはま|Yokohama|YHM
東神奈川|ひがしかながわ|Higashi-Kanagawa
新子安|しんこやす|Shin-Koyasu
鶴見|つるみ|Tsurumi
川崎|かわさき|Kawasaki|KWS
蒲田|かまた|Kamata
大森|おおもり|Ōmori
大井町|おおいまち|Ōimachi
品川|しながわ|Shinagawa|SGW
高輪ゲートウェイ|たかなわげーとうぇい|Takanawa Gateway
田町|たまち|Tamachi
浜松町|はままつちょう|Hamamatsuchō|HMC
新橋|しんばし|Shimbashi|SMB
有楽町|ゆうらくちょう|Yūrakuchō
東京|とうきょう|Tōkyō|TYO
神田|かんだ|Kanda|KND
秋葉原|あきはばら|Akihabara|AKB
御徒町|おかちまち|Okachimachi
上野|うえの|Ueno|UEN
鶯谷|うぐいすだに|Uguisudani
日暮里|にっぽり|Nippori|NPR
西日暮里|にしにっぽり|Nishi-Nippori
田端|たばた|Tabata
上中里|かみなかざと|Kami-Nakazato
王子|おうじ|Ōji
東十条|ひがしじゅうじょう|Higashi-Jūjō
赤羽|あかばね|Akabane|ABN
川口|かわぐち|Kawaguchi
西川口|にしかわぐち|Nishi-Kawaguchi
蕨|わらび|Warabi
南浦和|みなみうらわ|Minami-Urawa
浦和|うらわ|Urawa|URW
北浦和|きたうらわ|Kita-Urawa
与野|よの|Yono
さいたま新都心|さいたましんとしん|Saitama-Shintoshin
大宮|おおみや|Ōmiya|OMY`;

/** Default line when the LCD declares no stations: Keihin-Tohoku, numbered JK01-JK47 in list order. */
export const KEIHIN_TOHOKU = {
  letter: 'JK',
  color: '#00c8ff',
  stations: RAW.split('\n').map(line => {
    const [name, kana, en, code] = line.split('|');
    return { name, kana, en, code };
  }),
};

const key = value => String(value).normalize('NFKD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[\s\-_・駅*]/g, '');
const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

/**
 * The line colour is Railways Navigator's (`train.line.color`). Operators may still declare a line in the LCD's
 * JSON for trains Navigator knows nothing about: `line: {color, letter}` and
 * `stations: [{name, kana, en, code, number}]` in line order. Without `stations` the Keihin-Tohoku line supplies
 * readings and numbering (another screen may pass its own `preset` line). Only a declared list may contribute passed
 * stations, because the default list cannot know which of its stations exist in the world.
 */
export function lineFor(data = {}, train = null, preset = KEIHIN_TOHOKU) {
  const declared = Array.isArray(data.stations) ? data.stations.filter(station => text(station?.name)) : [];
  const custom = declared.length > 0;
  const letter = text(data.line?.letter) ?? (custom ? null : preset.letter);
  const stations = (custom ? declared : preset.stations).map((station, index) => {
    const ja = text(station.name);
    const number = letter ? String(text(String(station.number ?? '')) ?? index + 1).padStart(2, '0') : null;
    return { index, ja, kana: text(station.kana) ?? ja, en: text(station.en) ?? ja, code: text(station.code), number };
  });
  const byName = new Map();
  for (const station of stations) {
    for (const name of [station.ja, station.kana, station.en, station.code, station.number && letter + station.number]) {
      if (name && !byName.has(key(name))) byName.set(key(name), station);
    }
  }
  return {
    color: text(train?.line?.color) ?? text(data.line?.color) ?? preset.color,
    letter,
    stations,
    passes: custom,
    /**
     * Create station name → station on this line, or a plain entry that keeps the Create name. The spellings entered
     * at the station block (`train.stationNames`) replace the default line's and fill a plain entry; the kanji may
     * also be what places the station on the line. A station of the LCD's own list keeps what that list declares.
     */
    find(name) {
      if (!name) return null;
      const own = train?.stationNames?.[name];
      const kanji = text(own?.kanji);
      const station = byName.get(key(name)) ?? (kanji ? byName.get(key(kanji)) : null);
      if (station && (custom || !own)) return station;
      const ja = kanji ?? station?.ja ?? name;
      return { index: null, code: null, number: null, ...station, ja,
        kana: text(own?.kana) ?? station?.kana ?? ja, en: text(own?.en) ?? station?.en ?? ja };
    },
  };
}

const stationName = station => station?.name ?? station?.filter ?? null;

/** Stops ahead in the Create schedule, cut where the train turns back or repeats a station. */
function scheduledStops(train, here, line) {
  const schedule = train?.schedule;
  if (!schedule?.present || schedule.completed || !schedule.stops?.length) return [];
  const stops = schedule.stops;
  const start = schedule.entryIndex + (schedule.state === 'post_transit' ? 1 : 0);
  let first = stops.findIndex(stop => stop.entryIndex >= start);
  if (first < 0) {
    if (!schedule.cyclic) return [];
    first = 0;
  }
  const result = [];
  const seen = new Set(here ? [here.ja] : []);
  let previous = here?.index ?? null;
  let direction = 0;
  const count = schedule.cyclic ? stops.length : stops.length - first;
  for (let offset = 0; offset < count; offset++) {
    const stop = stops[(first + offset) % stops.length];
    // Navigation resolves only the current stop, including wildcard destination filters.
    const resolved = offset === 0 && schedule.state === 'in_transit' && stop.entryIndex === schedule.entryIndex
      && train.status !== 'at_station' && train.nextStation?.resolved ? text(train.nextStation.name) : null;
    const station = line.find(resolved ?? stop.filter);
    if (seen.has(station.ja)) break;
    if (station.index != null && previous != null) {
      const step = Math.sign(station.index - previous);
      if (direction && step !== direction) break;
      direction = step;
    }
    seen.add(station.ja);
    result.push({ station, learned: stop.learnedTravelSeconds, outgoingColor: stop.outgoingColor });
    previous = station.index;
    if (previous == null) direction = 0;
  }
  return result;
}

/**
 * Builds what the E233 LCD needs from TrainLCD's train info.
 * `ahead` lists upcoming stations with cumulative seconds from now (null when Create has not learned a leg yet).
 * Stations of a declared line between two stops are inserted with `pass: true`.
 */
export function buildRoute(train, data = {}, preset = KEIHIN_TOHOKU) {
  const line = lineFor(data, train, preset);
  const atStation = train?.status === 'at_station';
  const here = line.find(stationName(atStation ? train.currentStation : train?.lastDeparture?.station));
  let stops = scheduledStops(train, here, line);
  if (!stops.length && train?.nextStation && !atStation) {
    stops = [{ station: line.find(stationName(train.nextStation)), learned: null }];
  }

  const ahead = [];
  let previous = here?.index ?? null;
  let seconds = atStation ? train.departureSeconds : train?.arrivalSeconds;
  stops.forEach(({ station, learned, outgoingColor }, position) => {
    if (line.passes && previous != null && station.index != null) {
      const step = Math.sign(station.index - previous);
      for (let index = previous + step; index !== station.index; index += step) {
        ahead.push({ station: line.stations[index], pass: true, seconds: null });
      }
    }
    if (atStation || position > 0) seconds = seconds == null || learned == null ? null : seconds + learned;
    ahead.push({ station, pass: false, seconds, outgoingColor });
    previous = station.index;
  });

  const next = ahead.find(entry => !entry.pass)?.station ?? null;
  // Navigator knows the terminus of the running service; the JSON value only serves trains without one.
  const terminus = line.find(text(train?.destination?.name) ?? text(data.destination)) ?? ahead[ahead.length - 1]?.station ?? next;
  // The schedule may sign the train for something else (`destination`) or for a direction; 終点 still follows the terminus.
  const custom = train?.destination?.custom ? text(train.destination.label) : null;
  return { line, atStation, here, ahead, next, destination: custom ? line.find(custom) : terminus, terminus,
    direction: text(train?.direction), rapid: ahead.some(entry => entry.pass) };
}

/**
 * Share of the current leg already run, from Create's remaining track distance.
 * `leg` remembers the longest distance seen for this departure, so a screen opened mid-leg starts from there.
 */
export function legProgress(train, route, leg) {
  if (route.atStation || !route.here || train?.distanceMeters == null) return null;
  const id = `${train.lastDeparture?.sequence}|${route.next?.ja}`;
  if (leg.id !== id) Object.assign(leg, { id, length: 0 });
  leg.length = Math.max(leg.length, train.distanceMeters);
  return leg.length > 0 ? Math.min(1, Math.max(0, 1 - train.distanceMeters / leg.length)) : 0;
}

const SERVICE_EN = { 各駅停車: 'Local', 普通: 'Local', 快速: 'Rapid', 通勤快速: 'Commuter Rapid', 特別快速: 'Special Rapid',
  急行: 'Express', 特急: 'Limited Express' };

/**
 * Train type label and colour. Railways Navigator's category (`train.service`) wins; without Navigator
 * `data.type` or, failing that, passed stations decide between 快速 and 各駅停車.
 */
export function serviceOf(train, data, route) {
  const ja = text(train?.service?.name) ?? text(data.type) ?? (route.rapid ? '快速' : '各駅停車');
  const local = ja === '各駅停車' || ja === '普通';
  return { ja, en: SERVICE_EN[ja] ?? ja, color: text(train?.service?.color) ?? (local ? route.line.color : '#ff2000') };
}

/**
 * Which door message applies. Station door sides are relative to the direction the train entered,
 * so `lcdSide` is this LCD's side relative to travel (`train.display.travelSide`, remembered while stopped).
 */
export function doorKind(side, lcdSide) {
  if (!['left', 'right', 'both'].includes(side)) return null;
  if (lcdSide !== 'left' && lcdSide !== 'right') return side;
  return side === 'both' || side === lcdSide ? 'this' : 'opposite';
}
