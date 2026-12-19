import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor, hereName } from '../departures/board.js';
import { approachOf, APPROACH_FRAMES, handsOf, kanaOf, lineColor, messageOf, noticeOf, NOTICE_ENGLISH, onStretch, stationOf, stripOf } from './board.js';
import { stopsOf } from '../nankai-lcd/board.js';
import { NOTICE_LINES } from './notice-lines.js';
import './style.css';

// Departure board after the LCD boards on the Osaka Metro Chuo Line platforms: an analogue clock and the destination
// (reading, name, English, station number) on top; below, either the stations the coming train still has to pass
// ("次の電車" with the train as a blinking arrow / car) and a scrolling notice, or, as the train arrives and leaves,
// "電車にごちゅうい" with the train rushing at you, and "電車が発車します". Everything that blinks does so a second on,
// a second off (a 2 s CSS cycle); the picture of the train comes nearer in six one-second frames.
// Sizes are CSS px of the panel; the layout is worked out from its width and height.
const PAD = 6;
const GAP = 5;
const GREY = '#8085aa';
const SPEED = 90; // px per second the notice scrolls

const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));
const spaced = name => ([...name].length <= 3 ? [...name].join(' ') : name);

/** A word with its reading over it, as the board prints 電車 and 発車. */
function Ruby({ base, over }) {
  return <span class="seg ruby"><i>{over}</i><u>{base}</u></span>;
}

/** A Chinese or Korean line as the outlines of its glyphs (see tools/build_osaka_notice_lines.py), `size` px high. */
function Outline({ line, size }) {
  const { d, width, ascent, descent } = line;
  const height = ascent + descent;
  return <svg viewBox={`0 ${-ascent} ${width} ${height}`} width={(size * width) / height} height={size}><path d={d} fill="currentColor" /></svg>;
}

/**
 * The line under the Japanese notice, in three languages that take turns: English, Chinese, Korean, each for two
 * blinks (4 s), twelve seconds round.
 */
function Sub({ kind, width, size }) {
  const lines = NOTICE_LINES[kind];
  return <div class="sub" style={{ width: `${width}px`, height: `${size}px` }}>
    <div class="lang l1"><span style={{ fontSize: `${size * 0.88}px` }}>{NOTICE_ENGLISH[kind]}</span></div>
    <div class="lang l2"><Outline line={lines.zh} size={size} /></div>
    <div class="lang l3"><Outline line={lines.ko} size={size} /></div>
  </div>;
}

/** A line of notice text: the plain parts and the kanji with their readings all stand on the same baseline. */
const Plain = ({ children }) => <span class="seg"><u>{children}</u></span>;

/** The analogue clock: sixty ticks (the fives longer), 12 / 3 / 6 / 9, and the hour and minute hands. */
function Clock({ width, height, now }) {
  const size = Math.min(width, height), hands = handsOf(now);
  const centre = 50, ticks = [];
  for (let index = 0; index < 60; index++) {
    const major = index % 5 === 0;
    const angle = (index * 6 * Math.PI) / 180, outer = 47, inner = major ? 40 : 43.5;
    ticks.push(<line x1={centre + Math.sin(angle) * inner} y1={centre - Math.cos(angle) * inner}
      x2={centre + Math.sin(angle) * outer} y2={centre - Math.cos(angle) * outer}
      stroke="#f2f4ff" stroke-width={major ? 2.2 : 0.9} />);
  }
  const hand = (angle, length, width) => <line x1={centre - Math.sin((angle * Math.PI) / 180) * 7} y1={centre + Math.cos((angle * Math.PI) / 180) * 7}
    x2={centre + Math.sin((angle * Math.PI) / 180) * length} y2={centre - Math.cos((angle * Math.PI) / 180) * length}
    stroke="#f2f4ff" stroke-width={width} stroke-linecap="round" />;
  const numeral = (label, left, top) => <b class="numeral" style={{ left: `${left}%`, top: `${top}%`, fontSize: `${size * 0.12}px` }}>{label}</b>;
  return <div class="clock" style={{ width: `${width}px`, height: `${height}px` }}>
    <div class="face-box" style={{ left: `${(width - size) / 2}px`, top: `${(height - size) / 2}px`, width: `${size}px`, height: `${size}px` }}>
      <svg viewBox="0 0 100 100" width={size} height={size}>{ticks}{hand(hands.hour, 25, 4)}{hand(hands.minute, 36, 2.8)}<circle cx="50" cy="50" r="3" fill="#f2f4ff" /></svg>
      {numeral('12', 50, 24)}{numeral('3', 77, 50)}{numeral('6', 50, 76)}{numeral('9', 23, 50)}
    </div>
  </div>;
}

function Destination({ row, data, names, width, height }) {
  const spell = stationOf(data, row.destination, names);
  const kana = kanaOf(names, row.destination);
  const name = spaced(row.destination);
  const badge = spell.number;
  // Type sizes follow the shorter of the panel's height and its width, so a tall narrow panel does not overflow.
  const unit = Math.min(height, width * 0.38);
  const small = unit * 0.115;
  const name_width = width - 24 - (badge ? unit * 0.34 + 20 : 0);
  return <div class="destination" style={{ width: `${width}px`, height: `${height}px` }}>
    <div class="head">
      <span class="label"><b style={{ fontSize: `${small}px` }}>行先</b><small style={{ fontSize: `${small * 0.62}px` }}>Destination</small></span>
    </div>
    {kana && <div class="kana" style={{ fontSize: `${fit(kana, name_width, unit * 0.11, 1.05)}px` }}>{kana}</div>}
    <div class="name">
      <span style={{ fontSize: `${fit(name, name_width, unit * 0.34)}px` }}>{name}</span>
      {badge && <em class="badge" style={{ background: lineColor(data), fontSize: `${unit * 0.17}px` }}>{badge}</em>}
    </div>
    <div class="english" style={{ fontSize: `${fit(`for ${spell.plain ?? ''}`, width - 24, unit * 0.115, 0.56)}px` }}>{spell.plain ? `for ${spell.plain}` : ''}</div>
  </div>;
}

/** The arrow ⇨ and the car, both in orange, on one spot of the strip: one second each. */
/** The board's solid arrow: a short thick shaft and a chevron head, as in the photograph (328 x 246 units). */
const ArrowIcon = ({ color = '#ffa217' }) => <svg viewBox="0 0 328 246" width="100%" height="100%">
  <path d="M0 73 H133 L68 0 H198 L328 120 L198 246 H68 L133 168 H0 Z" fill={color} />
</svg>;
/** One orange carriage seen from the side: nine tall narrow windows, two bogies under the floor (345 x 215 units). */
const CarIcon = () => <svg viewBox="0 0 345 215" width="100%" height="100%">
  <path d="M3 5 H342 V150 L345 185 H0 L3 150 Z" fill="#ffa217" />
  {[0, 1, 2, 3, 4, 5, 6, 7, 8].map(index => <rect key={index} x={23 + index * 35.5} y="55" width="20" height="55" fill="#050505" />)}
  <path d="M28 185 H108 V213 H34 Z" fill="#ffa217" /><path d="M237 185 H317 L311 213 H237 Z" fill="#ffa217" />
  <path d="M108 185 H237 V203 H108 Z" fill="#ffa217" />
  <circle cx="52" cy="206" r="4" fill="#050505" /><circle cx="90" cy="206" r="4" fill="#050505" />
  <circle cx="255" cy="206" r="4" fill="#050505" /><circle cx="293" cy="206" r="4" fill="#050505" />
</svg>;

/** What a station's box holds: the name, its English and its number. */
const body = (slot, box, height, line) => <>
  <b style={{ fontSize: `${fit(slot.ja, box - 8, height * 0.4)}px` }}>{slot.ja}</b>
  {(slot.plain || slot.number) && <small>
    <span style={{ fontSize: `${fit(slot.plain ?? '', box - 8 - (slot.number ? height * 0.6 : 0), height * 0.2, 0.56)}px` }}>{slot.plain}</span>
    {slot.number && <em style={{ background: line, fontSize: `${height * 0.17}px` }}>{slot.number}</em>}
  </small>}
</>;

function Strip({ strip, width, height, line }) {
  const label = Math.min(width * 0.3, height * 3.1);
  const gap = Math.min(54, width * 0.1);
  const boxes = strip.slots.length;
  const box = (width - label - strip.slots.length * gap) / boxes;
  return <div class="strip" style={{ width: `${width}px`, height: `${height}px` }}>
    <div class="next" style={{ width: `${label}px`, fontSize: `${height * 0.3}px` }}><b>次の電車</b><small style={{ fontSize: `${height * 0.17}px` }}>Next Train</small></div>
    {strip.slots.map((slot, index) => <>
      <div class="link" style={{ width: `${gap}px` }}>
        {onStretch(strip, index)
          ? <><span class="icon swap-a"><ArrowIcon /></span><span class="icon swap-b"><CarIcon /></span></>
          : <span class="icon rest"><ArrowIcon color="#6c7090" /></span>}
      </div>
      <div class="station" style={{ width: `${box}px` }}>
        {body(slot, box, height, line)}
        {strip.at === index && <>
          <span class="mark swap-a" />
          <span class="fill swap-b">{body(slot, box, height, line)}</span>
        </>}
      </div>
    </>)}
  </div>;
}

/**
 * One picture of the train coming at the platform, after the board's own. The picture is 120 x 100 units: a pale portal
 * with an arched hole, and in it the train's face (pale body with a shallow arched roof, three grey windows, the lamp,
 * a green band, a ledge each side and an underframe on two legs) in a thin outline the colour of the picture's background (it shows only where the train overlaps the portal), growing from a speck until it
 * fills the picture. `width` is the face's width and `top` its roof's height, in those units.
 */
const PALE = '#cdd6f3';
function Frame({ width, top, tunnel }) {
  const x = fraction => (60 + width * (fraction - 0.5)).toFixed(2), y = fraction => (top + width * fraction).toFixed(2);
  const face = `M${x(0.04)} ${y(0.2)} Q${x(0.04)} ${y(0.045)} ${x(0.24)} ${y(0.03)} Q${x(0.5)} ${y(-0.012)} ${x(0.76)} ${y(0.03)} Q${x(0.96)} ${y(0.045)} ${x(0.96)} ${y(0.2)}`
    + ` V${y(0.88)} H${x(1)} V${y(0.935)} H${x(0.85)} V${y(1.05)} H${x(0.75)} V${y(0.975)} H${x(0.25)} V${y(1.05)} H${x(0.15)} V${y(0.935)} H${x(0)} V${y(0.88)} H${x(0.04)} Z`;
  const window = (from, to) => <rect x={x(from)} y={y(0.23)} width={(width * (to - from)).toFixed(2)} height={(width * 0.205).toFixed(2)} fill={GREY} />;
  return <svg viewBox="0 0 120 100" width="100%" height="100%">
    {tunnel && <path d="M22.8 17 H97.2 V82 H84.4 V49.1 A24.4 24.4 0 0 0 35.6 49.1 V82 H22.8 Z" fill={PALE} />}
    {tunnel && <path d="M35.6 82 V49.1 A24.4 24.4 0 0 1 84.4 49.1 V82 Z" fill="#6f7491" />}
    <path d={face} fill={PALE} stroke={GREY} stroke-width={Math.max(0.5, width * 0.012).toFixed(2)} stroke-linejoin="round" />
    {window(0.1125, 0.3525)}{window(0.4125, 0.5875)}{window(0.6475, 0.8875)}
    <rect x={x(0.12)} y={y(0.578)} width={(width * 0.76).toFixed(2)} height={(width * 0.16).toFixed(2)} fill="#14c896" />
    <circle cx="60" cy={y(0.11)} r={Math.max(0.7, width * 0.035).toFixed(2)} fill={GREY} />
  </svg>;
}

function Approaching({ width, height }) {
  return <div class="picture" style={{ width: `${width}px`, height: `${height}px` }}>
    {APPROACH_FRAMES.map((frame, index) => <div class={`frame f${index + 1}`}><Frame width={frame.width} top={frame.top} tunnel={frame.tunnel} /></div>)}
  </div>;
}

/** The big notice: lit (coloured face, dark letters) a second, then dim (dark face, coloured letters) a second. */
function Notice({ kind, width, height }) {
  const arriving = kind === 'arriving';
  // one frame round the picture and the notice, which touch: the 1.5 px border takes 3 px of each side
  const inner = width - 3, high = height - 3;
  const picture = arriving ? Math.min(high * 1.2, inner * 0.3) : 0;
  const panel = inner - picture;
  const big = Math.min(high * 0.42, panel / 9.4);
  const content = arriving
    ? <><b class="line" style={{ fontSize: `${big}px` }}><Ruby base="電車" over="でんしゃ" /><Plain>にごちゅうい</Plain></b>
      <Sub kind="arriving" width={panel} size={high * 0.17} /></>
    : <><b class="line" style={{ fontSize: `${big}px` }}><Ruby base="電車" over="でんしゃ" /><Plain>が</Plain><Ruby base="発車" over="はっしゃ" /><Plain>します</Plain></b>
      <Sub kind="leaving" width={panel} size={high * 0.17} /></>;
  return <div class={`notice ${kind}`} style={{ width: `${width}px`, height: `${height}px` }}>
    {arriving && <Approaching width={picture} height={high} />}
    <div class="blinker" style={{ width: `${panel}px`, height: `${high}px` }}>
      <div class="face lit">{content}</div>
      <div class="face dim">{content}</div>
    </div>
  </div>;
}

/** The notice along the bottom, as the boards scroll theirs: in from the right, out through the left. */
function Marquee({ message, width, height }) {
  const size = height * 0.52;
  const length = [...message].length * size + 16;
  const distance = width + length;
  const id = `scroll-${[...message].length}-${Math.round(width)}-${Math.round(height)}`;
  return <div class="marquee" style={{ width: `${width}px`, height: `${height}px` }}>
    <style>{`@keyframes ${id} { from { transform: translateX(${width}px); } to { transform: translateX(-${length}px); } }`}</style>
    <span style={{ fontSize: `${size}px`, animation: `${id} ${(distance / SPEED).toFixed(2)}s linear infinite` }}>{message}</span>
  </div>;
}

function Board() {
  const { data, station, width, height, clock: now } = useLcd();
  const names = station?.stationNames ?? null;
  const notice = noticeOf(station);
  const board = boardFor(data, station, 1);
  const first = board.rows[0];
  const inner = width - PAD * 2, tall = height - PAD * 2;

  if (board.state !== 'ok') {
    return <div class="sign"><div class="blank">{MESSAGES[board.state]}</div></div>;
  }

  const topHeight = Math.round(tall * (notice ? 0.57 : 0.58));
  const rest = tall - topHeight - GAP;
  const approach = approachOf(data, first, names);
  const label = station?.target?.label ?? data.station?.value;
  const here = hereName(data, station) ?? '当駅';
  // The English and the number may be keyed by the kanji or by the Create name.
  const spelled = stationOf(data, here, names), plain = stationOf(data, label, names);
  const own = { ja: here, en: spelled.en ?? plain.en, plain: spelled.plain ?? plain.plain, number: spelled.number ?? plain.number };
  const strip = !notice ? stripOf(approach ?? { stations: [], at: null }, own) : null;
  const message = !notice ? messageOf(first, stopsOf(data, first, names)) : null;
  const stripHeight = message ? Math.round((rest - GAP) * 0.52) : rest;
  const clockWidth = Math.min(topHeight, Math.round(inner * 0.34));

  return <div class="sign">
    <div class="top" style={{ height: `${topHeight}px` }}>
      <Clock width={clockWidth} height={topHeight} now={now} />
      <Destination row={first} data={data} names={names} width={inner - clockWidth - GAP} height={topHeight} />
    </div>
    {notice
      ? <Notice kind={notice} width={inner} height={rest} />
      : <>
        {strip
          ? <Strip strip={strip} width={inner} height={stripHeight} line={lineColor(data)} />
          : null}
        {message && <Marquee message={message} width={inner} height={rest - stripHeight - GAP} />}
      </>}
  </div>;
}

mount(Board);
