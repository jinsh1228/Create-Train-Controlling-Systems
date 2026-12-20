import { mount, useLcd } from '@trainlcd/sdk';
import { useEffect, useRef, useState } from 'preact/hooks';
import { bandSegments, buildRoute, languageAt, mapDirection, mapStops, serviceOf, typeLogo } from './route.js';
import './style.css';

// Door-top display after JR West's "WEST Vision": black header, light route map with stopping stations only.
// The map is laid out as if the train ran to the right and mirrored when it runs to the left.
// A wider panel shows more stations and a taller one centres the map; nothing is scaled.
const SLOT = 60;
const LEAD = 10;
const center = slot => LEAD + SLOT * slot + SLOT / 2;
// Length of the pointed end of the line; the band is 28 px high, so the point is about as long as the band is high.
const HEAD = 28;
// Stations between the lead-in and the pointed end of the line: 8 on a 512 wide panel.
const slotsFor = width => Math.floor((width - HEAD - 4) / SLOT);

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

const BEFORE = {
  next: { ja: '次は', kana: 'つぎは', en: 'Next' },
  arriving: { ja: 'まもなく', kana: 'まもなく', en: 'Arriving at' },
  stopping: { ja: 'ただいま', kana: 'ただいま', en: 'Now stopping at' },
};
const TERMINAL = { ja: '終点', kana: 'しゅうてん' };

function Numbering({ station, line }) {
  if (!station?.number || !line.letter) return null;
  return <div class="badge" style={{ background: line.color }}><small>{line.letter}</small><b>{station.number}</b></div>;
}

function ServiceType({ service, en }) {
  const logo = en ? null : typeLogo(service.ja);
  if (logo) return <div class="logo" aria-label={service.ja} style={{ color: service.color }}>{logo}</div>;
  const wide = !en && [...service.ja].length === 2;
  return <div class={`type${en ? ' en' : ''}${wide ? ' wide' : ''}`} style={{ color: service.color }}>{en ? service.en : service.ja}</div>;
}

function Header({ train, data, route, language, width }) {
  const { atStation, here, next, destination, terminus, direction } = route;
  const arriving = !atStation && (train?.status === 'arriving' || (train?.arrivalSeconds != null && train.arrivalSeconds <= 20));
  const station = atStation ? here : next;
  const terminal = station && terminus && station.ja === terminus.ja;
  const en = language === 'en';
  const service = serviceOf(train, data, route);

  let before = BEFORE[atStation ? 'stopping' : arriving ? 'arriving' : 'next'][language];
  if (terminal && !en) before = atStation ? TERMINAL[language] : `${before} ${TERMINAL[language]}`;

  const name = pick(station, language) || (atStation ? train?.currentStation?.name : train?.nextStation?.name) || '—';
  const wide = !en && [...name].length === 2;
  const size = en ? fit(name, width - 212, 34, 0.6) : fit(name, width - (wide ? 312 : 212), 46);
  // A direction set in the schedule replaces the destination, as 「大阪・神戸方面ゆき」; it has no English form.
  const goal = direction && !en ? `${direction}方面` : destination ? pick(destination, language) : '';

  return <section class="header">
    <div class="service">
      {route.line.letter && <div class="symbol" style={{ background: route.line.color }}>{route.line.letter}</div>}
      <ServiceType service={service} en={en} />
      {goal && (en
        ? <div class="goal en"><small>for</small><b>{goal}</b></div>
        : <div class="goal"><b>{goal}</b><small>ゆき</small></div>)}
    </div>
    {train?.carriage && <div class="car"><b>{train.carriage.number}</b><small>{en ? 'Car' : '号車'}</small></div>}
    <div class={`before${en ? ' en' : ''}`}>{before}</div>
    <Numbering station={station} line={route.line} />
    <div class={`name${en ? ' en' : ''}${wide ? ' wide' : ''}`} style={{ fontSize: `${size}px` }}>{name}</div>
  </section>;
}

function Label({ station, language }) {
  const name = pick(station, language);
  // Latin-only names (English, and Create stations named in Latin letters) lie on their side; names with kanji or kana
  // stand upright, so a station without its own English name keeps its Japanese name upright in the English turn.
  if (!/[^\u0000-\u024f\u2000-\u206f]/.test(name)) {
    return <div class="label en"><span style={{ fontSize: `${fit(name, 74, 13, 0.62)}px` }}>{name}</span></div>;
  }
  const chars = [...name];
  const size = Math.min(19, 68 / (Math.max(1, chars.length) * 1.04));
  return <div class={`label${chars.length <= 3 ? ' spread' : ''}`} style={{ fontSize: `${size}px` }}>
    {chars.map(char => <span>{char}</span>)}
  </div>;
}

function RouteMap({ route, language, direction, width }) {
  const { atStation, here, ahead, line } = route;
  const stops = mapStops(route, slotsFor(width));
  const flip = direction === 'left';
  // x and width are given as if the train ran to the right; a left-running map mirrors them.
  const at = (x, size = 0) => ({ left: `${flip ? width - x - size : x}px`, width: size ? `${size}px` : undefined });
  // The line always ends in an arrow: just past the last slot when the route ends there, otherwise at the edge.
  const ends = ahead.length > 0 && stops.filter(entry => !entry.here).length === ahead.filter(entry => !entry.pass).length;
  const barEnd = ends ? center(stops.length - 1) + 18 : width - HEAD;
  const bands = bandSegments(stops, route.incomingColor ?? line.color, center, barEnd);
  // Between stations the red triangle stands midway between the last station and the next stop.
  const marker = atStation || !here || stops.length < 2 ? null : (center(0) + center(1)) / 2;
  const head = flip ? `${HEAD},0 0,14 ${HEAD},28` : `0,0 ${HEAD},14 0,28`;

  return <section class="route">
    {stops.map((entry, slot) => {
      const passed = entry.here && !atStation;
      return <div class={`stop${passed ? ' passed' : ''}`} style={at(LEAD + SLOT * slot, SLOT)}>
        <Label station={entry.station} language={language} />
        {entry.station.number && line.letter && <div class="number" style={passed ? null : { background: line.color }}>
          {line.letter}{entry.station.number}
        </div>}
      </div>;
    })}
    <div class="shade" style={at(0, barEnd)} />
    {bands.map(({ start, width, color }) =>
      <div class="bar" key={start} style={{ ...at(start, width), background: color }} />)}
    <svg class="head" style={at(barEnd, HEAD)} width={HEAD} height="34" viewBox={`0 0 ${HEAD} 34`}>
      <g transform="translate(0 6)"><polygon points={head} fill="#2b2f45" /></g>
      <polygon points={head} fill={bands[bands.length - 1].color} />
    </svg>
    {stops.map((entry, slot) => {
      if (slot === 0 || !entry.skipped) return null;
      const middle = (center(slot - 1) + center(slot)) / 2;
      return <div class="dash" style={at(middle - 5, 10)} />;
    })}
    {stops.map((entry, slot) => {
      const current = entry.here && atStation;
      return <div class={`dot${current ? ' here' : ''}${entry.here && !atStation ? ' passed' : ''}`}
        style={at(center(slot) - 12, 24)}>{current && <div />}</div>;
    })}
    {marker != null && <svg class="train" style={at(marker - 10, 20)} width="20" height="24" viewBox="0 0 20 24">
      <polygon points={flip ? '18,2 18,22 2,12' : '2,2 2,22 18,12'} fill="#e60012" stroke="#fff" stroke-width="2" stroke-linejoin="round" />
    </svg>}
  </section>;
}

function Display() {
  const { train, data, width } = useLcd();
  const seconds = useSeconds();
  const route = buildRoute(train, data);
  const language = languageAt(seconds);
  // travelSide is null while stopped, so keep the side the train arrived with.
  const arrivedSide = useRef(null);
  if (train?.display?.travelSide) arrivedSide.current = train.display.travelSide;
  const side = train?.display?.travelSide ?? arrivedSide.current;

  return <>
    <Header train={train} data={data} route={route} language={language} width={width} />
    <RouteMap route={route} language={language} direction={mapDirection(side)} width={width} />
  </>;
}

mount(Display);
