import { mount, useTrain, formatDistance, formatDuration } from '@trainlcd/sdk';
import './style.css';

function Display() {
  const train = useTrain();
  return <>
    <header>{train?.name || 'TRAIN TELEMETRY'}</header>
    <main>
      <div class="speed">{train ? Math.round(train.speedKmh) : '—'}<small> km/h</small></div>
      <p>{train?.status || '列車データ未接続'}</p>
      <p>次駅: {train?.nextStation?.name || train?.nextStation?.filter || '—'}</p>
      <p>{formatDistance(train?.distanceMeters)} · 約 {formatDuration(train?.arrivalSeconds)}</p>
      <p>{train ? `${train.carriage.number} 号車 / ${train.carriageCount} 両 · ${train.carriage.passengers} 人乗車` : 'Create: TrainLCD'}</p>
    </main>
  </>;
}

mount(Display);
