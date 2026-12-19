import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { ink } from '../shared/color.js';
import { approachOf, bandColor, bandText, countOf, directionsOf, noticeOf, orderOf, outOfService, stopsOf, trainName } from './board.js';
import './style.css';

// Departure board after Nankai's full-colour platform boards: a plate with the platform number and directions,
// then each departure with 先発/次発 over its time, type and destination over a band in the type's colour with the
// English line, the first departure's stops, where the coming train is, and "まもなく発車します" as it leaves.
// Sizes are CSS px of the 512x256 panel; taller panels show more departures.
const PLATE = 92;
const HEADER = 22;
const BLOCK = 54;
const STOPS = 38;
const STRIP = 44;
const NOTICE = 56;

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
// Short names are spread out the way the boards space them: "な ん ば", "回　送".
const spaced = name => ([...name].length <= 3 ? [...name].join(' ') : name);

function Departure({ row, index, data, names, width }) {
  const service = row.service === '—' ? '' : row.service;
  const main = width - 84 - 50;
  const deadhead = outOfService(service);
  const band = deadhead ? 'Out of Service' : bandText(data, row, names);
  const named = trainName(row.name);
  const order = orderOf(index);
  const destination = deadhead ? '回　送' : spaced(row.destination);
  return <div class="departure">
    <div class="top">
      <div class="order">{order && <><b style={{ color: order.color }}>{order.ja}</b><small style={{ color: order.color }}>{order.en}</small></>}</div>
      <div class={`names${deadhead ? ' deadhead' : ''}`} style={{ width: `${main}px` }}>
        {!deadhead && (named
          ? <span class="service named"><small>{service}</small><i style={{ fontSize: `${fit(named, main * 0.34, 15)}px` }}>{named}</i></span>
          : <span class="service" style={{ fontSize: `${fit(service, main * 0.34, 21)}px` }}>{service}</span>)}
        <span class="destination" style={{ fontSize: `${fit(destination, main * 0.6, 24)}px` }}>{destination}</span>
      </div>
    </div>
    <div class="bottom">
      <div class="time">
        {row.state === 'cancelled' ? <b class="cancelled">運休</b> : <b>{clock(row.time)}</b>}
        {row.state === 'delayed' && <small>遅れ</small>}
      </div>
      <div class={`band${deadhead ? " center" : ""}`} style={{ width: `${main}px`, background: deadhead ? '#7b78b8' : bandColor(service, row.serviceColor, row.serviceColorSet),
        color: !deadhead && row.serviceColorSet ? ink(bandColor(service, row.serviceColor, true)) : undefined }}>
        <span style={{ fontSize: `${fit(band, main - 12, 12, 0.56)}px` }}>{band}</span>
      </div>
      <div class="cars">{row.carriages && <><b>{`${row.carriages}両`}</b><small>CARS</small></>}</div>
    </div>
  </div>;
}

function Stops({ row, data, names, width }) {
  const stops = stopsOf(data, row, names);
  if (!stops.ja) return <div class="stops" />;
  return <div class="stops">
    <div class="ja"><em>停車駅ー</em><span>{stops.ja}</span></div>
    {stops.en && <div class="en"><em>Stops—</em><span style={{ fontSize: `${fit(stops.en, width - 60, 10, 0.56)}px` }}>{stops.en}</span></div>}
  </div>;
}

/** A word with its reading over it, as the board prints 電車 and 到着. */
/** The reading {@code over} the {@code length} characters from {@code start} of the notice line (all full width). */
function Reading({ start, length, over }) {
  return <span class="reading" style={{ left: `${start * 1.08}em`, width: `${length * 1.08 - .08}em` }}><i>{over}</i></span>;
}

/** A solid block arrow. The lit one is shown and hidden every second. */
const Arrow = () => <svg viewBox="0 0 40 32" width="100%" height="100%">
  <path d="M3 11 H21 V4 L37 16 L21 28 V21 H3 Z" fill="currentColor" />
</svg>;

function Strip({ strip, width }) {
  const slots = [...strip.stations, { ja: '当駅', en: 'THIS STATION', here: true }];
  const box = Math.min(130, (width - 12 - (slots.length - 1) * 30) / slots.length);
  const body = slot => <>
    <b style={{ fontSize: `${fit(slot.ja, box - 6, 16)}px` }}>{slot.ja}</b>
    {(slot.en || slot.here) && <small>{slot.here ? slot.en : `${slot.en}${slot.number ? ` (${slot.number})` : ''}`}</small>}
  </>;
  return <div class="strip">{slots.map((slot, index) => <>
    {index > 0 && (strip.at === index - 0.5
      ? <div key="arrow-on" class="arrow on"><span class="swap-a"><Arrow /></span></div>
      : <div key="arrow" class="arrow"><Arrow /></div>)}
    <div key={strip.at === index ? 'slot-on' : 'slot'} class={`slot${strip.at === index ? ' on' : ''}${slot.here ? ' here' : ''}`} style={{ width: `${box}px` }}>
      {slot.here && <span class="rim" />}
      {body(slot)}
      {strip.at === index && <>
        <span class="fill swap-b">{body(slot)}</span>
      </>}
    </div>
  </>)}</div>;
}

function Board() {
  const { data, station, width, height } = useLcd();
  const inner = width - PLATE;
  const names = station?.stationNames ?? null;
  const notice = noticeOf(station);
  // The first departure's approach strip, worked out before counting rows so it can take its space.
  const first = boardFor(data, station, 1).rows[0];
  const strip = !notice && first ? approachOf(data, first, names) : null;
  const board = boardFor(data, station, countOf(height, HEADER, BLOCK, STOPS + (notice ? NOTICE : strip ? STRIP : 0)));
  const platform = (data.platform || station?.target?.platform || board.rows[0]?.platform)?.replace(/番線$/, '');
  const directions = directionsOf(data, board.rows, names);

  return <>
    <section class="plate" style={{ width: `${PLATE}px` }}>
      {platform && platform !== '—' && <b class="number" style={{ fontSize: `${fit(platform, 70, 64, 0.62)}px` }}>{platform}</b>}
      <div class="directions">{directions.map(direction => <div>
        <span style={{ fontSize: `${fit(direction.ja, PLATE - 10, 11)}px` }}>{direction.ja}</span>
        {direction.en && <small style={{ fontSize: `${fit(direction.en, PLATE - 10, 7.5, 0.56)}px` }}>{direction.en}</small>}
      </div>)}</div>
    </section>
    <section class="display" style={{ left: `${PLATE}px`, width: `${inner}px` }}>
      <div class="labels">
        <div class="time"><span>発車時刻</span><small>Departure</small></div>
        <div class="title"><span>列車／行先</span><small>Train / Destination</small></div>
      </div>
      {board.state !== 'ok'
        ? <div class="message">{MESSAGES[board.state]}</div>
        : <>
          <Departure row={board.rows[0]} index={0} data={data} names={names} width={inner} />
          <Stops row={board.rows[0]} data={data} names={names} width={inner} />
          {notice === 'leaving' && <div class="notice blink"><b>まもなく発車します</b><small>The train is leaving</small></div>}
          {notice === 'arriving' && <div class="notice arriving blink">
            <b>まもなく電車が到着します<Reading start={4} length={2} over="でんしゃ" /><Reading start={7} length={2} over="とうちゃく" /></b>
            <small>The train will be soon arriving</small>
          </div>}
          {strip && <Strip strip={strip} width={inner} />}
          {!notice && board.rows.slice(1).map((row, index) => <>
            <div class="rule" />
            <Departure key={row.key} row={row} index={index + 1} data={data} names={names} width={inner} />
          </>)}
        </>}
    </section>
  </>;
}

mount(Board);
