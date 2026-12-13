import { mount, useLcd, formatDistance, formatDuration } from '@trainlcd/sdk';
import logo from './logo.png';
import './style.css';

function Display() {
  const { train, data } = useLcd();
  const atStation = train?.status === 'at_station';
  const station = atStation ? train.currentStation : train?.nextStation;
  const title = station?.name || station?.filter || data.destination || 'Create: TrainLCD';
  const label = atStation ? '停車中 / NOW AT' : '次は / NEXT';
  const doors = { left: '左側のドアが開きます', right: '右側のドアが開きます', both: '両側のドアが開きます', none: 'この駅では自動開扉しません' }[station?.doors?.side];
  const detail = !train ? (data.message || '列車へ取り付けると運行情報を表示します')
    : train.status === 'waiting_signal' ? '信号待ち / Waiting for signal'
    : atStation ? `発車まで ${formatDuration(train.departureSeconds)}`
    : `${formatDistance(train.distanceMeters)}  ·  到着まで 約 ${formatDuration(train.arrivalSeconds)}`;
  // Not on a train yet: the CTCS logo and the hint, instead of a station.
  if (!train) return <>
    <main class="idle"><img class="logo" src={logo} alt="Create: Train Controlling Systems" /><div class="detail">{detail}</div></main>
  </>;
  return <>
    <header><strong>{train?.service?.name || data.service || 'LOCAL'}</strong><span>{train?.name || 'CREATE RAILWAY'}</span></header>
    <main><div class="label">{label}</div><h1>{title}</h1><div class="detail">{detail}</div></main>
    <footer>
      <span>{doors || (train?.lastDeparture ? `${train.lastDeparture.station.name} から出発` : 'Welcome aboard')}</span>
      <span>{train ? `${Math.round(train.speedKmh)} km/h` : 'TrainLCD'}</span>
    </footer>
  </>;
}

mount(Display);
