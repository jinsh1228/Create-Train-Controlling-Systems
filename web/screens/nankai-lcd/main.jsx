import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { bandColor, bandText, countOf, directionsOf, stopsOf, trainName } from './board.js';
import './style.css';

// Departure board after Nankai's full-colour platform boards: a plate with the platform number and directions,
// then each departure's time, type and destination over a band in the type's colour with the English line, and the
// first departure's stops. Sizes are CSS px of the 512x256 panel; taller panels show more departures.
const PLATE = 92;
const HEADER = 22;
const BLOCK = 58;
const STOPS = 32;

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

function Departure({ row, data, names, width, first }) {
  const service = row.service === '—' ? '' : row.service;
  const main = width - 84 - 54;
  const band = bandText(data, row, names);
  const named = trainName(row.name);
  const stops = first ? stopsOf(data, row, names) : null;
  return <div class="departure">
    <div class="head">
      <div class="time">
        {row.state === 'cancelled' ? <b class="cancelled">運休</b> : <b>{clock(row.time)}</b>}
        {row.state === 'delayed' && <small>遅れ</small>}
      </div>
      <div class="main" style={{ width: `${main}px` }}>
        <div class="names">
          {named
            ? <span class="service named"><small>{service}</small><i style={{ fontSize: `${fit(named, main * 0.34, 15)}px` }}>{named}</i></span>
            : <span class="service" style={{ fontSize: `${fit(service, main * 0.34, 20)}px` }}>{service}</span>}
          <span class="destination" style={{ fontSize: `${fit(row.destination, main * 0.6, 24)}px` }}>{row.destination}</span>
        </div>
        <div class="band" style={{ background: bandColor(service, row.serviceColor) }}>
          <span style={{ fontSize: `${fit(band, main - 12, 11, 0.56)}px` }}>{band}</span>
        </div>
      </div>
      <div class="cars">{row.carriages && <><b>{row.carriages}両</b><small>{`${row.carriages} cars`}</small></>}</div>
    </div>
    {stops?.ja && <div class="stops">
      <div><em>停車駅ー</em><span style={{ fontSize: `${fit(stops.ja, width - 80, 11)}px` }}>{stops.ja}</span></div>
      {stops.en && <div class="en"><em>Stops—</em><span style={{ fontSize: `${fit(stops.en, width - 70, 10, 0.56)}px` }}>{stops.en}</span></div>}
    </div>}
  </div>;
}

function Board() {
  const { data, station, width, height } = useLcd();
  const inner = width - PLATE;
  const board = boardFor(data, station, countOf(height, HEADER, BLOCK, STOPS));
  const names = station?.stationNames ?? null;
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
        : board.rows.map((row, index) => <>
          {index > 0 && <div class="rule" />}
          <Departure key={row.key} row={row} data={data} names={names} width={inner} first={index === 0} />
        </>)}
    </section>
  </>;
}

mount(Board);
