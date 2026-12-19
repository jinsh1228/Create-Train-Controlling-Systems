import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { approachOf, APPROACH_FRAMES, handsOf, kanaOf, lineColor, messageOf, noticeOf, onStretch, stationOf, stripOf } from './board.js';
import { stopsOf } from '../nankai-lcd/board.js';
import './style.css';

// Departure board after the LCD boards on the Osaka Metro Chuo Line platforms: an analogue clock and the destination
// (reading, name, English, station number) on top; below, either the stations the coming train still has to pass
// ("次の電車" with the train as a blinking arrow / car) and a scrolling notice, or, as the train arrives and leaves,
// "電車にごちゅうい" with the train rushing at you, and "電車が発車します". Everything that blinks does so a second on,
// a second off (a 2 s CSS cycle); the picture of the train comes nearer in six one-second frames.
// Sizes are CSS px of the panel; the layout is worked out from its width and height.
const PAD = 6;
const GAP = 5;
const GREY = '#8b8eb6';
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
const ArrowIcon = ({ color = '#ffa217' }) => <svg viewBox="0 0 40 32" width="100%" height="100%"><path d="M3 11 H21 V4 L37 16 L21 28 V21 H3 Z" fill="none" stroke={color} stroke-width="3" stroke-linejoin="round" /></svg>;
const CarIcon = () => <svg viewBox="0 0 40 32" width="100%" height="100%">
  <rect x="4" y="3" width="32" height="21" fill="#ffa217" /><rect x="8" y="7" width="7" height="7" fill="#050505" />
  <rect x="16.5" y="7" width="7" height="7" fill="#050505" /><rect x="25" y="7" width="7" height="7" fill="#050505" />
  <rect x="4" y="17" width="32" height="2.4" fill="#050505" /><circle cx="12" cy="27.5" r="3" fill="#ffa217" /><circle cx="28" cy="27.5" r="3" fill="#ffa217" />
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
 * One picture of the train coming at the platform, after the board's own: a white portal with an arched hole, the
 * train's face in it (white, three windows, a green band, the lamp) growing from a speck until it fills the picture.
 * `width` is the train's width and `bottom` where its feet stand, in 1/100 of the picture.
 */
function Frame({ width, bottom, tunnel }) {
  const height = width * 1.12, left = 50 - width / 2, top = bottom - height;
  // the face: shoulders cut off, the body straight down, a narrower skirt under it
  const x = fraction => (left + width * fraction).toFixed(2), y = fraction => (top + height * fraction).toFixed(2);
  const face = `M${x(0.2)} ${y(0)} H${x(0.8)} Q${x(1)} ${y(0)} ${x(1)} ${y(0.2)} V${y(0.8)} H${x(0.93)} V${y(1)} H${x(0.07)} V${y(0.8)} H${x(0)} V${y(0.2)} Q${x(0)} ${y(0)} ${x(0.2)} ${y(0)} Z`;
  const window = index => <rect x={left + width * (0.1 + index * 0.285)} y={top + height * 0.2} width={width * 0.25} height={height * 0.22} fill={GREY} />;
  return <svg viewBox="0 0 100 100" width="100%" height="100%">
    {tunnel && <path d="M19 15 H81 V80 H70 V50 A20 20 0 0 0 30 50 V80 H19 Z" fill="#f2f3fa" />}
    <path d={face} fill="#f2f3fa" />
    {window(0)}{window(1)}{window(2)}
    <rect x={left + width * 0.08} y={top + height * 0.52} width={width * 0.84} height={height * 0.13} fill="#12b89a" />
    <circle cx="50" cy={top + height * 0.09} r={Math.max(0.8, width * 0.04)} fill={GREY} />
  </svg>;
}

function Approaching({ size }) {
  return <div class="picture" style={{ width: `${size}px`, height: `${size}px` }}>
    {APPROACH_FRAMES.map((frame, index) => <div class={`frame f${index + 1}`}><Frame width={frame.width} bottom={frame.bottom} tunnel={frame.tunnel} /></div>)}
  </div>;
}

/** The big notice: lit (coloured face, dark letters) a second, then dim (dark face, coloured letters) a second. */
function Notice({ kind, width, height }) {
  const arriving = kind === 'arriving';
  const picture = arriving ? Math.min(height, width * 0.24) : 0;
  const panel = width - (arriving ? picture + GAP : 0);
  const big = Math.min(height * 0.42, panel / 9.4);
  const content = arriving
    ? <><b class="line" style={{ fontSize: `${big}px` }}><Ruby base="電車" over="でんしゃ" /><Plain>にごちゅうい</Plain></b>
      <small class="zh" style={{ fontSize: `${height * 0.17}px` }}>列车进站 请注意</small></>
    : <><b class="line" style={{ fontSize: `${big}px` }}><Ruby base="電車" over="でんしゃ" /><Plain>が</Plain><Ruby base="発車" over="はっしゃ" /><Plain>します</Plain></b>
      <small class="zh" style={{ fontSize: `${height * 0.17}px` }}>即将发车</small></>;
  return <div class={`notice ${kind}`} style={{ width: `${width}px`, height: `${height}px` }}>
    {arriving && <Approaching size={picture} />}
    <div class="blinker" style={{ width: `${panel}px`, height: `${height}px` }}>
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
  const here = station?.target?.label ?? data.station?.value ?? '当駅';
  const strip = !notice ? stripOf(approach ?? { stations: [], at: null }, { ja: here, ...stationOf(data, here, names) }) : null;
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
