import { mount, useLcd } from '@trainlcd/sdk';
import { useEffect, useRef, useState } from 'preact/hooks';
import { buildRoute, doorKind, legProgress, serviceOf } from './route.js';
import './style.css';

// Layout after NextStation's E233-1000 theme (960×540), redrawn for the 512×256 TrainLCD canvas.
// A wider panel shows more stations and a taller one centres the lower area; nothing is scaled.
const SLOT = 56;
const LEAD = 32;
// Stations between the lead-in and the pointed end of the line: 8 on a 512 wide panel.
const slotsFor = width => Math.floor((width - 2 * LEAD) / SLOT);
const center = slot => LEAD + SLOT * slot + SLOT / 2;

function useSeconds() {
  const [seconds, setSeconds] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setSeconds(value => value + 1), 1000);
    return () => clearInterval(timer);
  }, []);
  return seconds;
}

const pick = (station, language) => station?.[language] ?? '';
const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, text.length * ratio));

function Numbering({ station, line }) {
  if (!station?.number) return null;
  return <div class={`numbering${station.code ? " coded" : ""}`}>
    {station.code && <div class="code">{station.code}</div>}
    <div class="badge" style={{ background: line.color }}><div><small>{line.letter}</small><b>{station.number}</b></div></div>
  </div>;
}

function MainArea({ train, data, clock, route, language, width }) {
  const { atStation, here, next, destination, terminus, direction } = route;
  const status = train?.status;
  const departing = status === 'departing';
  const arriving = !atStation && (status === 'arriving' || (train?.arrivalSeconds != null && train.arrivalSeconds <= 20));
  const station = departing ? destination : atStation ? here : next;
  const terminal = !departing && station && terminus && station.ja === terminus.ja;
  const en = language === 'en';

  let before = en ? 'Next' : language === 'kana' ? 'つぎは' : '次は';
  if (arriving) before = en ? 'Arriving at' : 'まもなく';
  if (atStation) before = en ? 'Now stopping at' : 'ただいま';
  if (terminal && !en) before = atStation ? '終点' : arriving ? 'まもなく終点' : `${before}終点`;
  if (departing) before = en ? 'for' : '';

  const name = pick(station, language) || data.nextStation || '—';
  const size = en ? fit(name, width - 276, 36, 0.6) : fit(name, width - 276, 46);
  const service = serviceOf(train, data, route);

  return <section class="main">
    {!terminal && <div class={`type${en ? ' en' : ''}`} style={{ color: service.color }}>{en ? service.en : service.ja}</div>}
    {!terminal && !departing && destination && <div class="destination">
      {en ? `for ${destination.en}` : `${direction ? `${direction}方面` : destination.ja}　行`}
    </div>}
    {train?.carriage && <div class="car"><b>{train.carriage.number}</b><small>号車</small></div>}
    <div class="clock"><small>現在時刻</small><b>{clock.hour}:{String(clock.minute).padStart(2, '0')}</b></div>
    <div class={`before${en ? ' en' : ''}`}>{before}</div>
    <div class="station">
      <Numbering station={station} line={route.line} />
      <div class={`name${en ? ' en' : ''}${!en && name.length === 2 ? ' wide' : ''}`} style={{ fontSize: `${size}px` }}>{name}</div>
    </div>
    {departing && <div class="after">{en ? '' : '行'}</div>}
  </section>;
}

function RouteMap({ route, language, progress, width }) {
  const { atStation, here, ahead, line } = route;
  const count = slotsFor(width);
  const slots = [...(here ? [{ station: here, here: true }] : []), ...ahead].slice(0, count);
  // Between stations the marker runs from the last station to just short of the next stop's minutes box.
  const nextSlot = slots.findIndex(entry => !entry.here && !entry.pass);
  const marker = atStation ? center(0)
    : !here ? LEAD / 2
    : nextSlot < 0 ? center(0) + SLOT / 2
    : center(0) + (progress ?? 0.5) * (center(nextSlot) - 24 - center(0));
  const firstMinutes = slots.findIndex(entry => !entry.here && !entry.pass && entry.seconds != null);
  const en = language === 'en';
  // The line stops at the last slot when the route ends there, and runs off the edge otherwise.
  const ends = ahead.length && slots.length < count;
  const barEnd = ends ? center(slots.length - 1) + SLOT / 2 + 8 : width - 26;

  return <section class="route">
    {slots.map((entry, slot) => {
      const passed = !atStation && center(slot) < marker;
      const name = pick(entry.station, en ? 'en' : 'ja');
      return <div class={`stop${passed ? ' passed' : ''}${entry.pass ? ' pass' : ''}`} style={{ left: `${LEAD + SLOT * slot}px` }}>
        {en
          ? <div class="label en"><span style={{ fontSize: `${fit(name, 90, 15, 0.62)}px` }}>{name}</span></div>
          : <div class="label" style={{ fontSize: `${fit(name, 92, 22)}px` }}>{[...name].map(char => <span>{char}</span>)}</div>}
        <div class="jk">{entry.station.number ? `${line.letter}-${entry.station.number}` : ''}</div>
      </div>;
    })}
    <div class="bar passed" style={{ width: `${marker}px` }} />
    <div class="bar" style={{ left: `${marker}px`, width: `${barEnd - marker}px`, background: line.color }} />
    {!ends && <svg class="end" width="26" height="24" viewBox="0 0 26 24"><polygon points="0,0 12,0 24,12 12,24 0,24" fill={line.color} /></svg>}
    {slots.map((entry, slot) => {
      if (entry.here) return null;
      const left = center(slot);
      if (entry.pass) {
        return <svg class="chevron" style={{ left: `${left - 6}px` }} width="12" height="14" viewBox="0 0 16 18"><polygon points="0,0 6,0 16,9 6,18 0,18 10,9" fill="#fff" /></svg>;
      }
      return <>
        <div class="minutes" style={{ left: `${left - 13}px` }}>{entry.seconds == null ? '' : Math.max(1, Math.ceil(entry.seconds / 60))}</div>
        {slot === firstMinutes && <div class="min" style={{ left: `${left + 14}px` }}>(分)</div>}
      </>;
    })}
    <svg class="marker" style={{ left: `${marker - 11}px` }} width="24" height="30" viewBox="0 0 24 30">
      <polygon points="1,1 9,1 22,15 9,29 1,29" fill="#00b000" stroke="#000" stroke-width="1.5" stroke-linejoin="round" />
      <polygon points="2.5,2.5 8.5,2.5 20,15 8.5,15 2.5,15" fill="#40c800" />
    </svg>
    {!en && <div class="caption">のりかえ、待合わせ時間は含まれません。電車により多少時間が異なります。</div>}
  </section>;
}

const DOOR_TEXT = {
  this: ['こちら側のドアが開きます', 'Doors on this side will open.'],
  opposite: ['反対側のドアが開きます', 'Doors on the opposite side will open.'],
  left: ['左側のドアが開きます', 'Doors on the left side will open.'],
  right: ['右側のドアが開きます', 'Doors on the right side will open.'],
  both: ['両側のドアが開きます', 'Doors on both sides will open.'],
};

function Doors({ kind }) {
  const [ja, en] = DOOR_TEXT[kind];
  const arrows = kind !== 'opposite';
  return <section class={`doors${arrows ? '' : ' opposite'}`}>
    <div class="door-ja">{ja}</div>
    <div class="door-row">
      <svg class="arrow" width="40" height="40" viewBox="40 90 60 80"><polygon points="100,105 80,105 80,90 40,130 80,170 80,155 100,155" fill="#f00" /></svg>
      <div class="car-side">
        <div class="rail top" /><div class="rail bottom" />
        <div class="opening" />
        <div class="leaves"><div class="leaf"><div /></div><div class="leaf"><div /></div></div>
      </div>
      <svg class="arrow" width="40" height="40" viewBox="20 90 60 80"><polygon points="20,105 40,105 40,90 80,130 40,170 40,155 20,155" fill="#f00" /></svg>
    </div>
    <div class="door-en">{en}</div>
  </section>;
}

function Display() {
  const { train, data, clock, width } = useLcd();
  const seconds = useSeconds();
  const route = buildRoute(train, data);
  const progress = legProgress(train, route, useRef({}).current);
  const languages = ['ja', 'en', 'kana'];
  const language = languages[Math.floor(seconds / 3) % languages.length];
  const arriving = !route.atStation && (train?.status === 'arriving' || (train?.arrivalSeconds != null && train.arrivalSeconds <= 20));
  const doorStation = route.atStation ? train.currentStation : train?.nextStation;
  // travelSide is null while stopped, so keep the side the train arrived with.
  const arrivedSide = useRef(null);
  if (train?.display?.travelSide) arrivedSide.current = train.display.travelSide;
  const door = doorKind(doorStation?.doors?.side, train?.display?.travelSide ?? arrivedSide.current);
  const routeLanguage = Math.floor(seconds / 8) % 2 ? 'en' : 'ja';

  return <>
    <MainArea train={train} data={data} clock={clock} route={route} language={language} width={width} />
    {arriving && door ? <Doors kind={door} /> : <RouteMap route={route} language={routeLanguage} progress={progress} width={width} />}
  </>;
}

mount(Display);
