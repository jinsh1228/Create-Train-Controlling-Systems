import { mount, useLcd } from '@trainlcd/sdk';
import { concourseBoard } from './board.js';
import { ink } from '../shared/color.js';
import { bandColor, bandText, outOfService, remarksOf, rowsOf, trainName } from '../nankai-lcd/board.js';
import './style.css';

// Concourse board after Nankai's large terminal displays: one list of every departure of the platforms the board is
// set to (a whole station by name, or "1,2,3,4"), each with its time, type and destination over a band in the type's
// colour, the platform in a grey box and its stops in both languages, beside a plate with the line and the clock.
// The board lists the number of rows set in the designer (4 to 20), else 8 on a 2:1 panel and more on taller ones;
// everything in the list is drawn in units of 1/46 of a row, so more rows only make each row smaller. Large displays
// render at a higher resolution, so small rows stay readable.
const HEADER = 18;
const ROW = 46;

const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));
const clock = time => time.replace(/^0(\d:)/, '$1');
const spaced = name => ([...name].length <= 3 ? [...name].join(' ') : name);

function Row({ row, data, names, columns, u }) {
  const service = row.service === '—' ? '' : row.service;
  const deadhead = outOfService(service);
  const band = deadhead ? 'Out of Service' : bandText(data, row, names);
  const named = trainName(row.name);
  const destination = deadhead ? '回　送' : spaced(row.destination);
  const remarks = remarksOf(data, row, names);
  const platform = String(row.platform ?? '').replace(/番線$/, '');
  const title = columns.title;
  return <div class={row.blinking ? 'row blink' : 'row'}>
    <div class="time" style={{ width: `${columns.time}px` }}>
      {row.state === 'cancelled' ? <b class="cancelled">運休</b> : <b>{clock(row.time)}</b>}
      {row.state === 'delayed' && <small>遅れ</small>}
    </div>
    <div class="title" style={{ width: `${title}px` }}>
      <div class="names">
        {!deadhead && (named
          ? <span class="service named"><small>{service}</small><i style={{ fontSize: `${fit(named, title * 0.3, 11 * u)}px` }}>{named}</i></span>
          : <span class="service" style={{ fontSize: `${fit(service, title * 0.3, 20 * u)}px` }}>{service}</span>)}
        <span class="destination" style={{ fontSize: `${fit(destination, title * (deadhead ? 1 : 0.66), 21 * u)}px` }}>{destination}</span>
      </div>
      <div class="band" style={{ background: deadhead ? '#7b78b8' : bandColor(service, row.serviceColor, row.serviceColorSet),
        color: !deadhead && row.serviceColorSet ? ink(bandColor(service, row.serviceColor, true)) : undefined }}>
        <span style={{ fontSize: `${fit(band, title - 8 * u, 11 * u, 0.56)}px` }}>{band}</span>
      </div>
    </div>
    <div class="track" style={{ width: `${columns.track}px` }}>
      {platform && platform !== '—' && <b style={{ fontSize: `${fit(platform, columns.track - 6 * u, 26 * u, 0.6)}px` }}>{platform}</b>}
    </div>
    <div class="remarks">
      {remarks.ja && <div class="ja">{!remarks.plain && <em>停車駅ー</em>}<span>{remarks.ja}</span></div>}
      {remarks.en && <div class="en">{!remarks.plain && <em>Stops—</em>}<span>{remarks.en}</span></div>}
    </div>
  </div>;
}

function Side({ data, now, width }) {
  const line = data.line ?? {};
  const names = (line.name ?? '').split(/[・\s]+/).filter(Boolean);
  return <section class="side" style={{ width: `${width}px` }}>
    {names.length > 0 && <div class="line" style={{ background: line.color || '#00905a' }}>
      {names.map(name => <b style={{ fontSize: `${fit(name, width - 22, 16)}px` }}>{name}</b>)}
      {line.en && <small style={{ fontSize: `${fit(line.en, width - 22, 8, 0.6)}px` }}>{line.en}</small>}
    </div>}
    {data.direction && <div class="direction" style={{ fontSize: `${fit(data.direction, width - 10, 11)}px` }}>{data.direction}</div>}
    <div class="clock"><small>現在時刻</small><b style={{ fontSize: `${Math.min(26, width / 3.2)}px` }}>{now}</b></div>
  </section>;
}

function Board() {
  const { data, station, clock: now, width, height } = useLcd();
  const names = station?.stationNames ?? null;
  const side = Math.max(70, Math.round(width * 0.12));
  const inner = width - side;
  const columns = { time: Math.round(inner * 0.11), title: Math.round(inner * 0.32), track: Math.round(inner * 0.06) };
  const rows = rowsOf(data, height);
  const u = height / (rows * ROW + HEADER);
  const board = concourseBoard(data, station, rows);
  const time = now?.text ? clock(now.text.slice(0, 5)) : '';

  return <>
    <section class="list" style={{ width: `${inner}px`, fontSize: `${10 * u}px` }}>
      <div class="labels">
        <div style={{ width: `${columns.time}px` }}><span>発車時刻</span><small>Departure</small></div>
        <div style={{ width: `${columns.title}px` }}><span>列車／行先</span><small>Train / Destination</small></div>
        <div style={{ width: `${columns.track}px` }}><span>のりば</span><small>Track</small></div>
        <div class="wide"><span>停車駅／備考</span><small>Stops / Remarks</small></div>
      </div>
      {board.state !== 'ok'
        ? <div class="message">{MESSAGES[board.state]}</div>
        : board.rows.map(row => <Row key={row.key} row={row} data={data} names={names} columns={columns} u={u} />)}
    </section>
    <Side data={data} now={time} width={side} />
  </>;
}

mount(Board);
