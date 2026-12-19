import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { LED, directionOf, headerLine, ledColor, throughLines } from '../shared/jre-board.js';
import { Dots, condense } from '../shared/led.jsx';
import './style.css';

// Departure board after JR East's three-colour LED boards: grey header with the platform's line and direction,
// black LED panel with type, time, destination and platform. A taller panel shows more departures.
const HEADER = 62;
const LABELS = 18;
const ROW = 44;
const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

const fit = (text, width, max) => Math.min(max, width / Math.max(1, [...text].length));

function Kind({ row, header, width }) {
  const parts = [];
  if (row.line && row.line.name !== header.name) parts.push(row.line.name);
  const service = row.service === '—' ? '' : row.service;
  parts.push(`${service}${row.carriages ? `${row.carriages}両` : ''}`);
  const label = parts.filter(Boolean).join(' ');
  return <div class="kind" style={{ color: ledColor(row.serviceLedColor ?? (row.serviceColorSet ? row.serviceColor : row.line?.color ?? row.serviceColor)), fontSize: '30px',
    transform: `scaleX(${condense(label, width, 30)})` }}>{label}</div>;
}

function Destination({ name, width }) {
  const chars = [...name];
  const wide = chars.length === 2;
  // Two-character names are spaced like 「熱　海」: the gap is 0.6 em on each side of the space.
  const scale = wide ? Math.min(1, width / (34 * 3.2)) : condense(name, width, 34);
  return <div class={`destination${wide ? ' wide' : ''}`} style={{ fontSize: '34px', transform: `scaleX(${scale})` }}>{name}</div>;
}

function Board() {
  const { data, station, width, height } = useLcd();
  const board = boardFor(data, station, Math.max(1, Math.floor((height - HEADER - LABELS - 10) / ROW)));
  const header = headerLine(data, board.rows, station);
  const direction = directionOf(data, board.rows);
  const through = throughLines(board.rows, header);
  // Column widths follow the panel; the type column takes what the others leave.
  const time = Math.round(width * 0.18), destination = Math.round(width * 0.24), platform = Math.round(width * 0.1);
  const kind = width - 20 - time - destination - platform;

  return <>
    <header>
      <div class="line">
        <b>{header.name}</b>
        {header.en && <small>{header.en}</small>}
      </div>
      <div class="bar" style={{ background: header.color ?? '#f39800' }} />
      <div class="direction">
        {direction.ja && <b>{direction.ja}</b>}
        {direction.en && <small>{direction.en}</small>}
        {through.length > 0 && <span>{through.map(name => `（${name}）`).join('')}</span>}
      </div>
    </header>
    <main>
      <div class="labels">
        <span style={{ width: `${kind}px` }}>種　別</span>
        <span style={{ width: `${time}px` }}>時　刻</span>
        <span style={{ width: `${destination}px` }}>行　先</span>
        <span class="platform-label" style={{ width: `${platform}px` }}><i>のりば</i></span>
      </div>
      <div class="panel">
        {board.state !== 'ok'
          ? <div class="message led" style={{ color: LED.orange }}>{MESSAGES[board.state]}</div>
          : board.rows.map(row => <div key={row.key} class="row led">
            <div style={{ width: `${kind}px` }}><Kind row={row} header={header} width={kind - 6} /></div>
            <div class="time" style={{ width: `${time}px`, color: row.state === 'cancelled' ? LED.red : row.state === 'delayed' ? LED.orange : LED.green }}>
              {row.state === 'cancelled' ? '運休' : row.time}
            </div>
            <div style={{ width: `${destination}px`, color: LED.green }}><Destination name={row.destination} width={destination - 8} /></div>
            <div class="platform" style={{ width: `${platform}px`, color: LED.green }}>{row.platform === '—' ? '' : row.platform}</div>
          </div>)}
        <Dots width={width - 20} height={height - HEADER - LABELS - 10} />
      </div>
    </main>
  </>;
}

mount(Board);
