import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from './board.js';
import './style.css';

const MESSAGES = {
  unconfigured: ['駅名か、駅タグと番線を設定してください', 'Choose a station name, or a station tag and platform, in the LCD designer.'],
  loading: ['運行情報を読み込み中', 'Loading departures…'],
  empty: ['発車予定はありません', 'No upcoming departures.'],
  missing: ['駅が見つかりません', 'Check the selected station name or tag.'],
  inactive: ['運行情報を利用できません', 'Check Create Railways Navigator.'],
  error: ['運行情報を取得できません', 'Please try again later.'],
};
const STATUS = { scheduled: '予定', delayed: '遅れ', cancelled: '運休' };

function Departures() {
  const { data, station, clock, height } = useLcd();
  // Header 52, column titles 23 and footer 25 leave the rest to rows of 39: four on a 256 high panel.
  const board = boardFor(data, station, Math.floor((height - 100) / 39));
  return <>
    <header>
      <div class="heading"><small>DEPARTURES / 発車案内</small><h1>{board.title}</h1></div>
      <div class="clock"><small>現在時刻</small><b>{clock.text}</b></div>
    </header>
    <main>
      <div class="columns">
        <span class="time">時刻 / Time</span><span class="service">種別 / Service</span>
        <span class="destination">行先 / Destination</span><span class="platform">番線</span><span class="status">状況</span>
      </div>
      {board.state !== 'ok'
        ? <div class="message"><strong>{MESSAGES[board.state][0]}</strong><span>{MESSAGES[board.state][1]}</span></div>
        : <div class="entries">{board.rows.map(row => <div key={row.key} class={`entry ${row.state}`}>
          <div class="time"><b>{row.time}</b>{row.scheduled && <small>{row.scheduled} 予定</small>}</div>
          <div class="service" style={{ color: row.serviceColor ?? '#b5d9e2' }}>{row.service}</div>
          <div class="destination"><b>{row.destination}</b>{row.name && <small>{row.name}</small>}</div>
          <div class="platform">{row.platform}</div><div class="status">{STATUS[row.state]}</div>
        </div>)}</div>}
    </main>
    <footer><span>発車時刻は予測です / Estimated times</span><span>{clock?.source === 'minecraft' ? 'Create' : 'Create Railways Navigator'}</span></footer>
  </>;
}

mount(Departures);
