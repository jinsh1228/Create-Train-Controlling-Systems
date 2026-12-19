import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { destinationOf, groupsOf, noteOf, orderOf, rowsPerGroup, serviceOf, spread, statusOf } from './board.js';
import './style.css';

// Departure board after Hanshin's full-colour platform boards: up to two groups of platforms, each with a vertical
// direction plate and its departures as 先発/次発 over a ringed platform number, the time, the type box with its
// English name, the destination with its station number and a delay box, the first train's stops under it, and a
// ticker with the clock along the foot. Sizes are CSS px of the 512x256 panel; taller panels show more departures.
const FRAME = 3;
const PLATE = 40;
const ROW = 36;
const NOTE = 15;
const FOOT = 22;

const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

// Brackets in their vertical forms, as the plate writes them down the column.
const VERTICAL = { '(': '︵', ')': '︶'};

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));
const clock = time => time.replace(/^0(\d:)/, '$1');
// Two-character destinations are spread the way the boards space them: "西　宮".
const spaced = name => ([...name].length === 2 ? [...name].join('　') : name);

function Badge({ badge }) {
  if (!badge) return <div class="badge none" />;
  return <div class={`badge${badge.foreign ? ' foreign' : ''}`}><small>{badge.letters}</small><b>{badge.digits}</b></div>;
}

function Departure({ row, index, data, names, width }) {
  const service = row.service === '—' ? '' : row.service;
  const type = serviceOf(data, service, row.serviceColor, row.serviceColorSet);
  const place = destinationOf(data, row.destination, names);
  const status = statusOf(row);
  const order = orderOf(index);
  const platform = String(row.platform ?? '').replace(/番線$/, '');
  const box = 74;
  // The delay box keeps its place on every row, so destinations line up whether a train is late or not.
  const destination = width - 34 - 64 - box - 30 - 70;
  const shown = spaced(row.destination);
  return <div class="departure">
    <div class="order">{order && <small>{order}</small>}{platform && platform !== '—' && <b>{platform}</b>}</div>
    <div class="time">{row.state === 'cancelled' ? <s>{clock(row.time)}</s> : clock(row.time)}</div>
    <div class={`type${type.light ? ' light' : ''}`} style={{ width: `${box}px`, background: type.color, color: type.ink ?? undefined }}>
      <b style={{ fontSize: `${fit(spread(service || '　'), box - 6, 15)}px` }}>{spread(service || '　')}</b>
      {type.en && <small style={{ fontSize: `${fit(type.en, box - 6, 7, 0.62)}px` }}>{type.en}</small>}
    </div>
    <div class="destination" style={{ width: `${destination}px` }}>
      <b style={{ fontSize: `${fit(shown, destination, 19)}px` }}>{shown}</b>
      {place.en && <small style={{ fontSize: `${fit(place.en, destination, 7.5, 0.6)}px` }}>{place.en}</small>}
    </div>
    <Badge badge={place.badge} />
    <div class="status">{status && <div class="box"><b>{status.ja}</b><small>{status.en}</small></div>}</div>
  </div>;
}

function Note({ row }) {
  const note = noteOf(row);
  if (!note) return <div class="note" />;
  return <div class="note">{note.stops ? <><em>停車駅</em><span>{note.stops}</span></> : <span>{note.text}</span>}</div>;
}

function Group({ group, data, names, width, count }) {
  const columns = group.direction ?? [];
  const tall = Math.max(...columns.map(column => [...column].length), 1) + (columns.length ? 2 : 0);
  return <div class="group">
    <div class="plate" style={{ width: `${PLATE}px` }}>
      {columns.map((column, index) => <div class="column" style={{ fontSize: `${Math.min(13, 92 / tall, (PLATE - 6) / columns.length)}px` }}>
        {[...column].map(char => <span>{VERTICAL[char] ?? char}</span>)}
        {index === 0 && <span class="area">{[...'方面'].map(char => <span>{char}</span>)}</span>}
      </div>)}
    </div>
    <div class="rows">
      {group.rows.length
        ? group.rows.slice(0, count).map((row, index) => <>
          {index > 0 && <div class="rule" />}
          <Departure key={row.key} row={row} index={index} data={data} names={names} width={width - PLATE} />
          {index === 0 && <Note row={row} />}
        </>)
        : <div class="message">{MESSAGES.empty}</div>}
    </div>
  </div>;
}

function Ticker({ rows }) {
  const late = rows.find(row => row.state === 'delayed');
  const message = late
    ? { text: `ただいま、列車が遅れて運転しています。ご迷惑をおかけしております。  Trains are running behind schedule.`, color: '#ff9a1a' }
    : rows.some(row => row.state === 'cancelled')
      ? { text: '一部の列車が運休しています。  Some trains are cancelled.', color: '#ff4a3a' }
      : { text: '本日もご乗車いただきましてありがとうございます。  Thank you for riding with us.', color: '#3cff5a' };
  return <div class="ticker"><div class="scroll" style={{ color: message.color }}><span>{message.text}</span></div></div>;
}

function Board() {
  const { data, station, clock: now, width, height } = useLcd();
  const names = station?.stationNames ?? null;
  const board = boardFor(data, station, 40);
  const inner = width - FRAME * 2;
  const groups = board.state === 'ok' ? groupsOf(data, board.rows) : [];
  const share = (height - FRAME * 2 - FOOT - Math.max(0, groups.length - 1) * 2) / Math.max(1, groups.length);
  const count = rowsPerGroup(share, ROW, NOTE);
  const time = now?.text ? now.text.slice(0, 5) : '';

  return <div class="frame" style={{ inset: `0`, borderWidth: `${FRAME}px` }}>
    <div class="groups">
      {board.state !== 'ok'
        ? <div class="message">{MESSAGES[board.state]}</div>
        : groups.map((group, index) => <>
          {index > 0 && <div class="divider" />}
          <Group group={group} data={data} names={names} width={inner} count={count} />
        </>)}
    </div>
    <div class="foot" style={{ height: `${FOOT}px` }}>
      <Ticker rows={board.rows} />
      <div class="now"><small>現在時刻</small><b>{clock(time)}</b></div>
    </div>
  </div>;
}

mount(Board);
