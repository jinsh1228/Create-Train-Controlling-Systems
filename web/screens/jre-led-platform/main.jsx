import { mount, useLcd } from '@trainlcd/sdk';
import { boardFor } from '../departures/board.js';
import { LED, directionOf, headerLine, ledColor, numberingOf } from '../shared/jre-board.js';
import { Dots, PixelText, boardStation, snap } from '../shared/led.jsx';
import { FRAME, HEADER, LED_WIDTH, ROW, ems, englishLines, kindOf, layoutOf, platformOf } from './board.js';
import './style.css';

// JR East LED departure board with a printed header: the platform number, the line name over its English name, the
// line symbol (black letters on white in a line-colour frame) over a line-colour bar and the direction; below, LED rows of type, time, destination and car count.
// With `part` set, one display shows only the header (printed on the mount) or only the LED panel.
// Fonts chosen in the signage settings arrive as the families trainlcd-heading, trainlcd-headingEn and trainlcd-rows.
// The CSS fallback fills most of a row. Minecraft glyphs use their native 16-dot height.
const FONT = 40;
const COLUMNS = { kind: [44, 254], time: [303, 101], destination: [411, 107], cars: [524, 104] };
const MESSAGES = {
  unconfigured: '駅名か、駅タグと番線を設定してください',
  loading: '運行情報を読み込み中です',
  empty: '発車予定はありません',
  missing: '駅が見つかりません',
  inactive: '運行情報を利用できません',
  error: '運行情報を取得できません',
};

const fit = (text, width, max, ratio = 1) => Math.min(max, width / Math.max(1, [...text].length * ratio));

/** LED text in one column, narrowed when it does not fit. */
function Cell({ column, color, y, align = 'left', children }) {
  const [left, width] = COLUMNS[column];
  const text = String(children ?? '');
  // Two-character destinations are spaced over three characters like 「品　川」.
  const label = column === 'destination' && [...text].length === 2 ? [...text].join('　') : text;
  const scale = Math.min(1, (width - 4) / Math.max(1, ems(label) * FONT));
  return <div class="cell" style={{ left: `${left}px`, width: `${width}px`, color, justifyContent: align }}>
    <PixelText text={label} width={width - 4} size={32} color={color} box={{ x: left, y, width, height: ROW, align }}><span style={{ transform: `scaleX(${scale})`, transformOrigin: align === 'right' ? 'right center' : align === 'center' ? 'center' : 'left center' }}>
      {label}
    </span></PixelText>
  </div>;
}

function Row({ row, index, top }) {
  const time = row.state === 'cancelled' ? '運休' : row.time;
  const timeColor = row.state === 'cancelled' ? LED.red : row.state === 'delayed' ? LED.orange : LED.green;
  return <div class="row led" style={{ top: `${index * ROW}px` }}>
    <Cell y={top + index * ROW} column="kind" color={ledColor(row.serviceLedColor ?? row.serviceColor)}>{kindOf(row)}</Cell>
    <Cell y={top + index * ROW} column="time" color={timeColor} align="right">{time}</Cell>
    <Cell y={top + index * ROW} column="destination" color={LED.orange} align="center">{row.destination === '—' ? '' : row.destination}</Cell>
    <Cell y={top + index * ROW} column="cars" color={LED.green} align="right">{row.carriages ? `${row.carriages}両` : ''}</Cell>
  </div>;
}

/** The LED panel, LED_WIDTH wide and `height` tall, its rows centred top to bottom. */
function Panel({ board, rows, height }) {
  const top = snap(Math.max(0, (height - rows * ROW) / 2));
  return <main style={{ width: `${LED_WIDTH}px`, height: `${height}px` }}>
    <div class="rows" style={{ top: `${top}px` }}>
      {board.state !== 'ok'
        ? <div class="message led" style={{ color: LED.orange, height: `${Math.min(height, rows * ROW)}px` }}><PixelText text={MESSAGES[board.state]} width={LED_WIDTH - 8} size={28} color={LED.orange} box={{ x: 0, y: top, width: LED_WIDTH, height: Math.min(height, rows * ROW) }} /></div>
        : board.rows.map((row, index) => <Row key={row.key} row={row} index={index} top={top} />)}
    </div>
    <Dots width={LED_WIDTH} height={height} color="#060606" id="jre-platform" />
  </main>;
}

function Header({ data, board, station, width }) {
  const header = headerLine(data, board.rows, station);
  const direction = directionOf(data, board.rows, 4, name => numberingOf(data, name, station?.stationNames)?.en);
  const platform = platformOf(data, board.rows);
  // The symbol stands a little right of centre as on the photo; the names end left of it, the direction starts right.
  const symbol = Math.round(width * 0.537);
  const number = Math.round(width * 0.074);
  const names = symbol - 9 - number - 80;
  const span = width - symbol - 72;
  const en = englishLines(direction.en);
  const color = header.color ?? '#f68b1e';
  return <header style={{ width: `${width}px` }}>
    <div class="number" style={{ left: `${number}px`, fontSize: `${fit(platform, 68, 46, 0.62)}px` }}>{platform}</div>
    <div class="names" style={{ right: `${width - symbol + 9}px` }}>
      <b style={{ fontSize: `${fit(header.name, names, 26)}px` }}>{header.name}</b>
      {header.en && <small style={{ fontSize: `${fit(header.en, names, 12, 0.55)}px` }}>{header.en}</small>}
    </div>
    <div class="bar" style={{ left: `${symbol}px`, background: color }} />
    {header.letter && <div class="symbol" style={{ left: `${symbol}px`, borderColor: color,
      fontSize: `${fit(header.letter, 13, 10, 0.62)}px` }}>{header.letter}</div>}
    <div class="direction" style={{ left: `${symbol + 30}px`, width: `${span}px` }}>
      {direction.ja && <b style={{ fontSize: `${fit(direction.ja, span, 16)}px` }}>{direction.ja}</b>}
      {en.map(line => <small style={{ fontSize: `${fit(line, span, 11, 0.5)}px` }}>{line}</small>)}
    </div>
  </header>;
}

function Board() {
  const { data, station: source, width, height } = useLcd();
  const station = boardStation(source);
  const layout = layoutOf(data.part, width, height);
  // A printed header shows the mount through everything it does not draw.
  document.body.style.background = layout.part === 'sign' ? 'transparent' : '';
  const board = boardFor(data, station, Math.max(1, layout.rows));
  const scaled = { width: `${layout.width}px`, height: `${layout.height}px`, transform: `scale(${layout.scale})` };
  if (layout.part === 'sign') {
    return <div class="board" style={scaled}><Header data={data} board={board} station={station} width={layout.width} /></div>;
  }
  if (layout.part === 'led') {
    return <div class="board" style={scaled}><Panel board={board} rows={layout.rows} height={layout.height} /></div>;
  }
  return <div class="board housing" style={{ ...scaled, left: `${layout.left}px` }}>
    <Header data={data} board={board} station={station} width={HEADER.width} />
    <div class="frame" style={{ left: `${FRAME.left}px`, top: `${HEADER.height}px` }}>
      <Panel board={board} rows={layout.rows} height={layout.ledHeight} />
    </div>
  </div>;
}

mount(Board);
