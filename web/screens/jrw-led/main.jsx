import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { LED, directionOf, headerLine, numberingOf } from '../shared/jre-board.js';
import { Dots, condense, PixelText, boardStation, glyphRun, snap } from '../shared/led.jsx';
import { approachGeometry, approachLine, delayOf, destinationOf, layoutOf, noticeOf, typeColor } from './board.js';
import './style.css';

// Departure board after JR West's three-colour LED boards: black header with the platform number, line symbol and
// direction, bilingual column titles, and an LED panel for type, time, destination and delay.
// The bottom line shows where the first train is among the stations before this one.
// With `part` set, one display shows only the header (printed on the mount, see layoutOf) or only the LED panel.
// Fonts chosen in the signage settings arrive as the families trainlcd-heading, trainlcd-headingEn and trainlcd-rows.
const HEADER = 50;
const LABELS = 20;
const ROW = 32;
const LINE = 38;
const FONT = 26;

const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};
// Delay sits beside the type, where JR West boards show the train name, boarding position and delay; the row's notice
// takes its place.
const COLUMNS = [['type', '種　別', 'Type', 0.24], ['delay', '遅　れ', 'Delay', 0.2], ['time', '時　刻', 'Departure Time', 0.17],
  ['destination', '行　先', 'Destination', 0.39]];
// "停車中" fills the delay column; the other two notices run on over the time.
const NOTICES = { arriving: '電車がまいります', standing: '停　車　中', leaving: 'まもなく発車' };

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));
const spaced = name => ([...name].length === 2 ? [...name].join('　') : name);

/** Text at the LED height, narrowed to its column when it is too long. */
function Led({ text, width, color, x, y, size = FONT, cls = '' }) {
  return <div class={`cell ${cls}`} style={{ color, width: `${width}px` }}>
    <PixelText text={text} width={width - 6} size={size} color={color} box={{ x, y, width, height: ROW, align: cls === 'type' ? 'left' : 'center', inset: 4 }}><span style={{ fontSize: `${size}px`, transform: `scaleX(${condense(text, width - 6, size)})` }}>{text}</span></PixelText>
  </div>;
}

function Row({ row, widths, here, index }) {
  const lcd = useLcd();
  const y = index * ROW;
  const destinationX = widths.type + widths.delay + widths.time;
  const service = row.service === '—' ? '' : spaced(row.service);
  const destination = destinationOf(row, here);
  const delay = delayOf(row);
  const time = row.time.replace(/^0(\d)/, '$1').replace(':', '：');
  const shown = destination.direction ? destination.name : spaced(destination.name);
  const scale = condense(shown, widths.destination - (destination.direction ? 34 : 6), FONT);
  const nameWidth = widths.destination - (destination.direction ? 34 : 6);
  const run = glyphRun(shown, lcd, nameWidth, FONT);
  const suffixLeft = run ? snap(destinationX + 4) - destinationX + run.width + 2 : 6 + [...shown].length * FONT * scale;
  const notice = noticeOf(row);
  const wide = notice === 'arriving' || notice === 'leaving';
  const box = wide ? widths.delay + widths.time : widths.delay;
  return <div class="row led">
    <Led x={0} y={y} text={service} width={widths.type} color={typeColor(row)} cls="type" />
    {notice
      ? <div class={`cell notice ${wide ? 'blink' : ''}`} style={{ width: `${box}px` }}>
        <PixelText text={NOTICES[notice]} width={box - 6} size={FONT} box={{ x: widths.type, y: y + 2, width: box, height: 28 }} color="#2b221c" alternateColor={wide ? LED.orange : undefined}>
          <span style={{ fontSize: `${FONT}px`, transform: `scaleX(${condense(NOTICES[notice], box - 6, FONT)})` }}>{NOTICES[notice]}</span>
        </PixelText>
      </div>
      : <Led x={widths.type} y={y} text={delay} width={widths.delay} color={LED.red} size={20} />}
    {!wide && <Led x={widths.type + widths.delay} y={y} text={time} width={widths.time} color={LED.orange} />}
    <div class="cell destination" style={{ width: `${widths.destination}px`, color: LED.green }}>
      <PixelText text={shown} width={nameWidth} size={FONT} color={LED.green} box={{ x: destinationX, y, width: widths.destination, height: ROW, align: 'left', inset: 4 }}>
        <span style={{ fontSize: `${FONT}px`, transform: `scaleX(${scale})` }}>{shown}</span>
      </PixelText>
      {destination.direction && <small style={{ left: suffixLeft, top: ROW - 19, width: 26, height: 14 }}><PixelText text="方面" width={26} size={13} color={LED.green} box={{ x: destinationX + suffixLeft, y: y + ROW - 19, width: 26, height: 14 }} /></small>}
    </div>
  </div>;
}

/**
 * A pentagon pointing right, outlined, with a filled copy over it where the train is. The copy blinks every second,
 * and being its own nodes it never inherits the outline's colours in the in-game renderer.
 */
function Box({ label, x, y, width, lit }) {
  const h = 28, tip = 10, size = `${fit(label, width - tip - 8, 20)}px`;
  const pentagon = filled => <>
    <div class={`body${filled ? ' lit' : ''}`} style={{ width: `${width - tip}px`, height: `${h}px` }} />
    <svg style={{ left: `${width - tip - 1}px` }} width={tip + 1} height={h} viewBox={`0 0 ${tip + 1} ${h}`}>
      <polyline points={`0,1 1,1 ${tip},${h / 2} 1,${h - 1} 0,${h - 1}`}
        fill={filled ? LED.orange : 'none'} stroke={LED.orange} stroke-width="2" />
    </svg>
    <span class={filled ? 'lit' : undefined} style={{ fontSize: size }}><PixelText text={label} width={width - tip - 8} size={20} box={{ x: x + 4, y, width: width - 16, height: h }} color={filled ? "#2b221c" : LED.orange} /></span>
  </>;
  return <div class="box" style={{ left: `${x}px`, width: `${width}px` }}>
    {pentagon(false)}
    {lit && <div key="fill" class="fill">{pentagon(true)}</div>}
  </div>;
}

/** The hollow arrow between two boxes, with a blinking filled copy over it while the train runs between them. */
function Arrow({ x, width, lit }) {
  const arrow = filled => <svg class={`arrow${filled ? ' fill' : ''}`} style={{ left: `${x}px` }} width={width} height="20" viewBox="0 0 30 20">
    <polygon points="1,6 16,6 16,1 29,10 16,19 16,14 1,14" fill={filled ? LED.orange : 'none'} stroke={LED.orange}
      stroke-width="1.8" stroke-linejoin="round" />
  </svg>;
  return <>{arrow(false)}{lit && arrow(true)}</>;
}

function Approach({ rows, width, height }) {
  const { stations, lit } = approachLine(rows);
  if (lit == null || !stations.length) return null;
  const labels = [...stations.map(spaced), '当　駅'];
  const geometry = approachGeometry(width, labels.length);
  const top = snap(height - 34);
  return <div class="approach" style={{ width: `${width}px`, top }}>
    {labels.map((label, index) => {
      const { x, box, arrow, arrowX } = geometry[index];
      return <>
        <Box label={label} x={snap(x)} y={top + 1} width={Math.max(2, snap(box))} lit={lit === index} />
        {index < labels.length - 1 && <Arrow x={arrowX} width={arrow} lit={lit === index + 0.5} />}
      </>;
    })}
  </div>;
}

function Board() {
  const { data, station: source, width: screenWidth, height } = useLcd();
  const station = boardStation(source);
  const layout = layoutOf(data.part, screenWidth, height, HEADER + LABELS);
  const width = layout.layoutWidth;
  // A printed header shows the mount through everything it does not draw.
  document.body.style.background = layout.part === 'sign' ? 'transparent' : '';
  const rows = Math.max(1, Math.floor((layout.part === 'sign' ? 256 : layout.ledHeight - LINE - 2) / ROW));
  const board = boardFor(data, station, rows);
  const header = headerLine(data, board.rows, station);
  const names = station?.stationNames;
  const direction = directionOf(data, board.rows, 6, name => numberingOf(data, name, names)?.en);
  const platform = (data.platform || station?.target?.platform || board.rows[0]?.platform)?.replace(/番線$/, '');
  const through = Array.isArray(data.through) ? data.through.filter(item => item?.letter) : [];
  const inner = width - 16;
  const widths = Object.fromEntries(COLUMNS.map(([key, , , share]) => [key, Math.floor(inner * share)]));
  widths.destination += inner - widths.type - widths.time - widths.destination - widths.delay;
  const here = station?.target?.label;
  const left = 44 + Math.max(110, 9 * [...header.name].length + 22);

  const heading = <>
    <header>
      <div class="number" style={{ fontSize: `${fit(platform ?? '', 34, 38, 0.6)}px` }}>{platform && platform !== '—' ? platform : ''}</div>
      <div class="identity">
        <div class="symbol" style={{ background: header.color ?? '#e60012' }}>{header.letter ?? ''}</div>
        <div class="names"><b>{header.name}</b>{header.en && <small>{header.en}</small>}</div>
        {through.length > 0 && <div class="through">{through.map(item =>
          <i style={{ background: item.color ?? '#555' }}>{item.letter}</i>)}</div>}
      </div>
      <div class="direction" style={{ left: `${left}px` }}>
        {direction.ja && <b style={{ fontSize: `${fit(direction.ja, width - left - 10, 12)}px` }}>{direction.ja}</b>}
        {direction.en && <small style={{ fontSize: `${fit(direction.en, width - left - 10, 8, 0.52)}px` }}>{direction.en}</small>}
      </div>
    </header>
    <div class="labels">
      {COLUMNS.map(([key, ja, en]) => <div class={key === 'type' || key === 'destination' ? 'text-label' : ''}
        style={{ width: `${widths[key]}px` }}><b>{ja}</b><small>{en}</small></div>)}
    </div>
  </>;
  if (layout.part === 'sign') {
    return <div class="sign" style={{ width: `${width}px`, height: `${HEADER + LABELS}px`, transform: `scale(${layout.scale})` }}>
      {heading}
    </div>;
  }
  return <>
    {layout.part === 'all' && heading}
    <main style={layout.part === 'led' ? { marginTop: '6px' } : {}}>
      <div class="rows">
        {board.state !== 'ok'
          ? <div class="message led" style={{ color: LED.orange }}><PixelText text={MESSAGES[board.state]} width={inner - 8} size={24} color={LED.orange} box={{ x: 0, y: 0, width: inner, height: 128 }} /></div>
          : board.rows.map((row, index) => <Row key={row.key} row={row} widths={widths} here={here} index={index} />)}
      </div>
      <Approach rows={board.rows} width={inner} height={layout.ledHeight} />
      <Dots width={inner} height={layout.ledHeight} color="#0b0805" id="jrw" />
    </main>
  </>;
}

mount(Board);
