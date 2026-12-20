import { buildRoute as buildLineRoute, lineFor as lineForPreset } from '../keihin-tohoku/route.js';

// Default line: JR-A12 米原 → JR-A85 姫路 (琵琶湖線・JR京都線・JR神戸線), numbered as JR West signs them.
const RAW = `米原|まいばら|Maibara
彦根|ひこね|Hikone
南彦根|みなみひこね|Minami-Hikone
河瀬|かわせ|Kawase
稲枝|いなえ|Inae
能登川|のとがわ|Notogawa
安土|あづち|Azuchi
近江八幡|おうみはちまん|Omi-Hachiman
篠原|しのはら|Shinohara
野洲|やす|Yasu
守山|もりやま|Moriyama
栗東|りっとう|Ritto
草津|くさつ|Kusatsu
南草津|みなみくさつ|Minami-Kusatsu
瀬田|せた|Seta
石山|いしやま|Ishiyama
膳所|ぜぜ|Zeze
大津|おおつ|Otsu
山科|やましな|Yamashina
京都|きょうと|Kyoto
西大路|にしおおじ|Nishioji
桂川|かつらがわ|Katsuragawa
向日町|むこうまち|Mukomachi
長岡京|ながおかきょう|Nagaokakyo
山崎|やまざき|Yamazaki
島本|しまもと|Shimamoto
高槻|たかつき|Takatsuki
摂津富田|せっつとんだ|Settsu-Tonda
JR総持寺|じぇいあーるそうじじ|JR-Sojiji
茨木|いばらき|Ibaraki
千里丘|せんりおか|Senrioka
岸辺|きしべ|Kishibe
吹田|すいた|Suita
東淀川|ひがしよどがわ|Higashi-Yodogawa
新大阪|しんおおさか|Shin-Osaka
大阪|おおさか|Osaka
塚本|つかもと|Tsukamoto
尼崎|あまがさき|Amagasaki
立花|たちばな|Tachibana
甲子園口|こうしえんぐち|Koshienguchi
西宮|にしのみや|Nishinomiya
さくら夙川|さくらしゅくがわ|Sakura-Shukugawa
芦屋|あしや|Ashiya
甲南山手|こうなんやまて|Konan-Yamate
摂津本山|せっつもとやま|Settsu-Motoyama
住吉|すみよし|Sumiyoshi
六甲道|ろっこうみち|Rokkomichi
摩耶|まや|Maya
灘|なだ|Nada
三ノ宮|さんのみや|Sannomiya
元町|もとまち|Motomachi
神戸|こうべ|Kobe
兵庫|ひょうご|Hyogo
新長田|しんながた|Shin-Nagata
鷹取|たかとり|Takatori
須磨海浜公園|すまかいひんこうえん|Sumakaihinkoen
須磨|すま|Suma
塩屋|しおや|Shioya
垂水|たるみ|Tarumi
舞子|まいこ|Maiko
朝霧|あさぎり|Asagiri
明石|あかし|Akashi
西明石|にしあかし|Nishi-Akashi
大久保|おおくぼ|Okubo
魚住|うおずみ|Uozumi
土山|つちやま|Tsuchiyama
東加古川|ひがしかこがわ|Higashi-Kakogawa
加古川|かこがわ|Kakogawa
宝殿|ほうでん|Hoden
曽根|そね|Sone
ひめじ別所|ひめじべっしょ|Himeji-Bessho
御着|ごちゃく|Gochaku
東姫路|ひがしひめじ|Higashi-Himeji
姫路|ひめじ|Himeji`;

/** The JR Kyoto/Kobe line used when the LCD declares no stations of its own. */
export const JR_KYOTO_KOBE = {
  letter: 'A',
  color: '#0072bc',
  stations: RAW.split('\n').map((line, index) => {
    const [name, kana, en] = line.split('|');
    return { name, kana, en, number: index + 12 };
  }),
};

const text = value => (typeof value === 'string' && value.trim() ? value.trim() : null);

export const lineFor = (data = {}, train = null) => lineForPreset(data, train, JR_KYOTO_KOBE);
export function buildRoute(train, data = {}) {
  const route = buildLineRoute(train, data, JR_KYOTO_KOBE);
  const schedule = train?.schedule;
  // Keep the boundary visible when it moves into the first slot. Use schedule order
  // rather than a station-name lookup: a return trip can visit the junction twice.
  if (route.here && schedule?.present && !schedule.completed && schedule.stops?.length) {
    const start = schedule.entryIndex + (schedule.state === 'post_transit' ? 1 : 0);
    const stops = schedule.stops;
    const next = stops.findIndex(stop => stop.entryIndex >= start);
    const last = (next < 0 ? stops.length : next) - 1;
    const index = last < 0 && schedule.cyclic && !schedule.truncated ? stops.length - 1 : last;
    if (index >= 0 && route.line.find(stops[index].filter)?.ja === route.here.ja) {
      route.hereColor = stops[index].outgoingColor;
      const previous = index > 0 ? stops[index - 1] : schedule.cyclic && !schedule.truncated ? stops[stops.length - 1] : null;
      route.incomingColor = previous?.outgoingColor;
    }
  }
  return route;
}

// English names follow JR West's announcements; colours are this screen's defaults for trains without a Navigator colour.
const SERVICES = {
  普通: ['Local', '#ffffff'], 各駅停車: ['Local', '#ffffff'], 快速: ['Rapid Service', '#ff9e1b'],
  区間快速: ['Regional Rapid Service', '#ff9e1b'], 新快速: ['Special Rapid Service', '#4fb6ff'],
  特急: ['Limited Express', '#ff4040'],
};

// Type logos in the bundled JRW-LOGO font (西日本方向幕ロゴ), which draws each type as one glyph.
// The mapping follows the font's own table (ロゴ文字について.txt); types without a logo are set in the text font.
const LOGOS = {
  新快速: '①', 普通: '②', 各駅停車: '②', 快速: '③', 急行: '⑤', 区間急行: '⑥', 区間快速: '⑦', シャトル: '⑧',
  臨時: '⑨', 団体: '⑩', 関空快速: '⑪', みやこ路快速: '⑬', 丹波路快速: '⑭', 紀州路快速: '⑮', 大和路快速: '⑯',
  若狭路快速: '⑰', 出雲路快速: '⑱', 安芸路快速: '⑲', 快特: '⑳', 快速急行: 'Ⅱ', 特急: 'Ⅶ', 特別快速: 'Ⅷ',
  通勤快速: 'Ⅸ', 通勤特快: 'Ⅹ', 通勤快特: '㍉', 但馬路快速: '㌔', 直通快速: '㍍',
};

/**
 * Train type label and colour on the black header. Railways Navigator's category (`train.service`) wins;
 * without Navigator `data.type` or, failing that, passed stations decide between 快速 and 普通.
 */
export function serviceOf(train, data, route) {
  const ja = text(train?.service?.name) ?? text(data?.type) ?? (route.rapid ? '快速' : '普通');
  const [en, color] = Object.hasOwn(SERVICES, ja) ? SERVICES[ja] : [ja, '#ffffff'];
  return { ja, en, color: text(train?.service?.color) ?? color, local: ja === '普通' || ja === '各駅停車' };
}

/** Only a complete train type name selects a glyph. The font's code points are internal to this screen. */
export const typeLogo = name => Object.hasOwn(LOGOS, name) ? LOGOS[name] : null;

/** The station names cycle Japanese → hiragana → English, each shown for `seconds`. */
export const LANGUAGES = ['ja', 'kana', 'en'];
export const languageAt = (elapsed, seconds = 4) => LANGUAGES[Math.floor(elapsed / seconds) % LANGUAGES.length];

/**
 * Which way the route map runs on this LCD. A passenger facing an LCD on the right-hand wall (relative to travel)
 * sees the train heading to their left, and the other way round; unknown sides follow the left-running layout of the
 * real displays. `lcdSide` is `train.display.travelSide`, remembered while stopped.
 */
export function mapDirection(lcdSide) {
  return lcdSide === 'left' ? 'right' : 'left';
}

/**
 * Up to `count` stopping stations from the current (or last departed) one, with the number of stations a rapid train
 * passes before each. Passed stations are shown as dashes on the line rather than as slots.
 */
export function mapStops(route, count) {
  const stops = route.here ? [{ station: route.here, here: true, skipped: 0, outgoingColor: route.hereColor }] : [];
  let skipped = 0;
  for (const entry of route.ahead) {
    if (entry.pass) {
      skipped++;
      continue;
    }
    stops.push({ station: entry.station, here: false, skipped, seconds: entry.seconds, outgoingColor: entry.outgoingColor });
    skipped = 0;
    if (stops.length >= count) break;
  }
  return stops;
}

// Work in travel order. The display mirrors these coordinates for the opposite wall.
export function bandSegments(stops, initial, center, end) {
  const segments = [];
  let start = 0, color = initial;
  stops.forEach(({ outgoingColor }, slot) => {
    if (!/^#[0-9a-f]{6}([0-9a-f]{2})?$/i.test(outgoingColor) || outgoingColor === color) return;
    const x = center(slot);
    segments.push({ start, width: x - start, color });
    start = x;
    color = outgoingColor;
  });
  segments.push({ start, width: end - start, color });
  return segments;
}
