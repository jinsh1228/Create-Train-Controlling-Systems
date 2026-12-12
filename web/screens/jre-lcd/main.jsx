import { mount, useLcd } from '@trainlcd/sdk';
import { useEffect, useState } from 'preact/hooks';
import { boardFor } from '../departures/board.js';
import { directionOf, headerLine, numberingOf, serviceEnglish, stripOf } from '../shared/jre-board.js';
import './style.css';

// Departure board after JR East's full-colour LCD boards: line and direction, the next departures with numbered
// destinations, where the coming trains are among the stations before this one, and a large platform number.
const PLATFORM = 96;
const TOP = 40;
const ROW = 50;
const STRIP = 74;
const MAX_ROW = 76;

const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

function useSeconds() {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setSeconds(value => value + 1), 1000);
    return () => clearInterval(timer);
  }, []);
  return seconds;
}

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));
// "09:43" → "9:43", as JR East boards write the hour.
const clock = time => time.replace(/^0(\d:)/, '$1');

/** A station's English name from the numbering list, or its own name. */
function english(data, name, names) {
  return numberingOf(data, name, names)?.en ?? name;
}

function Badge({ numbering, color }) {
  if (!numbering?.number) return null;
  return <div class="badge" style={{ borderColor: color }}><small>{numbering.letter}</small><b>{numbering.number}</b></div>;
}

function Row({ row, data, names, color, en, width, height }) {
  const service = row.service === '—' ? '' : row.service;
  const serviceText = en ? serviceEnglish(data, service) ?? service : service;
  const numbering = numberingOf(data, row.destination, names);
  const destination = en ? english(data, row.destination, names) : row.destination;
  const nameWidth = width * 0.5 - (numbering?.number ? 34 : 0);
  return <div class={`row ${row.state}`} style={{ height: `${height}px` }}>
    <div class="service" style={{ color: row.serviceColor && !/^#fff/i.test(row.serviceColor) ? row.serviceColor : '#fff',
      fontSize: `${fit(serviceText, width * 0.27, 19, en ? 0.58 : 1)}px` }}>{serviceText}</div>
    <div class="time">
      {row.state === 'cancelled' ? <span class="cancelled">運休</span> : <Clock time={clock(row.time)} />}
      {row.state === 'delayed' && <small>{en ? 'Delayed' : '遅れ'}</small>}
    </div>
    <div class="destination">
      <Badge numbering={numbering} color={color} />
      <span style={{ fontSize: `${fit(destination, nameWidth, 27, en ? 0.6 : 1)}px` }}>{destination}</span>
    </div>
  </div>;
}

/** "9:43" with the colon set apart, as the boards draw it. */
function Clock({ time }) {
  const [hour, minute] = time.split(':');
  if (minute == null) return <b class="clock">{time}</b>;
  return <b class="clock">{hour}<i>:</i>{minute}</b>;
}

/** Two cars seen from the side, light grey with a darker roof, a window band and the line colour below it. */
function Train({ color }) {
  const car = x => <>
    <path d={`M${x + 1} 4.5Q${x + 1} 1 ${x + 4.5} 1H${x + 16.5}Q${x + 20} 1 ${x + 20} 4.5V14H${x + 1}Z`} fill="#eef1f4" stroke="#7d8896" stroke-width="0.8" />
    <path d={`M${x + 2} 4Q${x + 2.5} 2 ${x + 5} 2H${x + 16}Q${x + 18.5} 2 ${x + 19} 4Z`} fill="#c3cad3" />
    {[3, 7, 11, 15].map(dx => <rect x={x + dx} y="5.5" width="3" height="3" rx="0.4" fill="#556170" />)}
    <rect x={x + 1.4} y="10" width="18.2" height="1.6" fill={color} />
  </>;
  return <svg width="42" height="17" viewBox="0 0 42 17">
    {car(0)}{car(21)}
    <rect x="3" y="14.5" width="36" height="1.6" fill="#5b6470" />
  </svg>;
}

/** Spaces a two-character name, 「品　川」. */
const spaced = name => ([...name].length === 2 ? [...name].join('\u3000') : name);

function Strip({ strip, width, color, en, data, names }) {
  const count = strip.stations.length + 1;
  const margin = 24;
  const x = slot => margin + (slot + 0.5) * (width - 2 * margin) / count;
  const name = station => (en ? english(data, station, names) : spaced(station));
  return <div class="strip">
    <div class="track" />
    {strip.stations.map((station, slot) => <div class="stop" style={{ left: `${x(slot) - 34}px` }}>
      <span style={{ fontSize: `${fit(name(station), 60, 12, en ? 0.58 : 1)}px` }}>{name(station)}</span>
    </div>)}
    <div class="stop here" style={{ left: `${x(count - 1) - 34}px` }}><span>{en ? 'Here' : '当　駅'}</span></div>
    {strip.trains.map(train => {
      // A train between two stations points at its place on the line with a red stalk and dot.
      const between = !Number.isInteger(train.slot);
      return <>
        {between && <div class="stalk" style={{ left: `${x(train.slot) - 1}px` }} />}
        {between && <div class="spot" style={{ left: `${x(train.slot) - 4}px` }} />}
        <div class={`train${between ? ' between' : ''}`} style={{ left: `${x(train.slot) - 21}px` }}><Train color={color} /></div>
      </>;
    })}
  </div>;
}

/** A thin rule that fades out at both ends, between the sections of the board. */
const Rule = () => <div class="rule" />;

function Board() {
  const { data, station, width, height } = useLcd();
  const seconds = useSeconds();
  const en = Math.floor(seconds / 4) % 2 === 1;
  const inner = width - PLATFORM;
  // Rows share the height above the strip, so the strip stays at the bottom without a gap.
  const count = Math.max(1, Math.floor((height - TOP - STRIP) / ROW));
  const board = boardFor(data, station, count);
  const shown = Math.max(1, board.rows.length || count);
  // Each row is followed by a 1 px rule, and one more rule sits under the top row.
  const rowHeight = Math.min(MAX_ROW, Math.floor((height - TOP - STRIP - 1 - shown) / shown));
  const header = headerLine(data, board.rows, station);
  // Spellings entered at the station blocks, keyed by the names this board shows.
  const names = station?.stationNames;
  const color = header.color ?? '#00b2e5';
  // The symbol letter is the operator's, or the numbering list's when this station or the first destination is on it.
  const letter = header.letter ?? numberingOf(data, station?.target?.label, names)?.letter
    ?? numberingOf(data, board.rows[0]?.destination, names)?.letter ?? null;
  const direction = directionOf(data, board.rows, 5, name => numberingOf(data, name, names)?.en);
  const directionEn = direction.en;
  const platform = (data.platform || station?.target?.platform || board.rows[0]?.platform)?.replace(/番線$/, '');
  // The line name takes up to 45 % of the top row and the direction fits in what is left.
  const lineText = en && header.en ? header.en : header.name;
  const lineRatio = en && header.en ? 0.56 : 1;
  const lineSize = fit(lineText, inner * 0.45, 19, lineRatio);
  const lineWidth = [...lineText].length * lineSize * lineRatio;
  const directionText = (en && directionEn) || direction.ja || '';
  const directionRatio = en && directionEn ? 0.55 : 1;

  return <>
    <section class="display" style={{ width: `${inner}px` }}>
      <div class="top">
        <div class="symbol" style={{ background: color }}>{letter}</div>
        <div class="line" style={{ fontSize: `${lineSize}px` }}>{lineText}</div>
        <div class="direction" style={{ fontSize: `${fit(directionText, inner - 84 - lineWidth, 15, directionRatio)}px` }}>
          {directionText}
        </div>
      </div>
      <Rule />
      {board.state !== 'ok'
        ? <div class="message">{MESSAGES[board.state]}</div>
        : <div class="rows">{board.rows.map(row => <>
          <Row key={row.key} row={row} data={data} names={names} color={color} en={en} width={inner} height={rowHeight} />
          <Rule />
        </>)}</div>}
      <Strip strip={stripOf(board.rows)} width={inner} color={color} en={en} data={data} names={names} />
    </section>
    <section class="platform" style={{ left: `${inner}px`, width: `${PLATFORM}px` }}>
      {platform && platform !== '—' && <b style={{ fontSize: `${fit(platform, 80, 120, 0.62)}px` }}>{platform}</b>}
    </section>
  </>;
}

mount(Board);
