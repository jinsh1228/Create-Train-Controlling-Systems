import { mount, useLcd } from '@trainlcd/sdk';
import './style.css';

const units = text => [...text].reduce((n, c) => n + (c.codePointAt(0) < 256 ? 0.61 : 1), 0);
const size = (text, width, max) => Math.min(max, width / Math.max(1, units(text)));
const ink = '#36dcae';

// Five rows of growing dots merge into the line. Two curved ends form the directional cut.
const dots = Array.from({ length: 72 }, (_, i) => {
  const r = 0.62 + i * 0.037;
  return Array.from({ length: 5 }, (_, j) =>
    `M${2 + i * 4.2} ${2 + j * 4.4}m-${r} 0a${r} ${r} 0 1 1 ${2*r} 0a${r} ${r} 0 1 1 -${2*r} 0`).join('');
}).join('');

function Stripe({ reverse, width, height }) {
  return <div style={{ position: 'absolute', top: '53%', width, height: height * 0.061 }}>
    <svg width={width} height={height * 0.061} viewBox="0 0 800 22" preserveAspectRatio="none">
      <path fill={ink} transform={reverse ? 'translate(800 0) scale(-1 1)' : undefined}
        d={dots + 'M294 0H690L678 12Q668 22 651 22H294ZM698 22L710 10Q720 0 739 0H800V22Z'}/>
    </svg>
  </div>;
}

function Code({ value, x, y, diameter }) {
  if (!value) return null;
  const [, prefix, number] = value.match(/^([^0-9]+?)\s*([0-9]+)$/u) || ['', '', value];
  const row = (text, bottom) => <div style={{ width: '100%', lineHeight: 1,
    fontSize: size(text, diameter * 0.8, diameter * (bottom ? 0.34 : 0.29)) }}>{text}</div>;
  return <div class="code" style={{ left: x - diameter / 2, top: y - diameter / 2, width: diameter, height: diameter }}>
    {prefix && row(prefix, false)}
    {prefix && <div class="rule" style={{ height: Math.max(1, diameter / 42), margin: diameter * 0.024 }}/>}
    {row(number, true)}
  </div>;
}

function Sign() {
  const { data, width: w, height: h } = useLcd();
  const get = key => typeof data[key] === 'string' ? data[key] : '';
  const name = get('here');
  const kana = get('kana');
  const en = get('hereEn');
  const reverse = data.reverse === true;
  const d = Math.min(w * 0.066, h * 0.165);
  const line = (text, x, y, span, max, align = 'center') =>
    <div class="line" style={{ left: w*x, top: h*y, width: w*span, textAlign: align, fontSize: size(text, w*span, h*max) }}>{text}</div>;
  const sub = Math.min(h * 0.088, w * 0.87 / Math.max(1, units(kana) + units(en)*1.25));
  const adjacent = right => {
    const key = right ? 'right' : 'left';
    const next = right !== reverse;
    const x = right ? 0.58 : 0.101;
    const align = right ? 'right' : 'left';
    return <section style={{ color: next ? '#f4f6fa' : '#bec3ca' }}>
      <Code value={get(key+'Number')} x={w*(right ? 0.947 : 0.053)} y={h*0.744} diameter={d}/>
      {line(get(key), x, 0.691, 0.319, 0.081, align)}
      {line(get(key+'En'), x, 0.795, 0.319, 0.063, align)}
    </section>;
  };
  return <>
    {line([...name].length <= 4 ? [...name].join('   ') : name, 0.036, 0.198, 0.928, 0.208)}
    <div class="reading" style={{ gap: w * 0.018 }}>
      <span style={{ fontSize: sub }}>{kana}</span>
      {kana && en && <div style={{ background: ink, width: w * 0.003, height: h * 0.134 }}/>}
      <span style={{ fontSize: sub * 1.25 }}>{en}</span>
    </div>
    <Stripe reverse={reverse} width={w} height={h}/>
    {adjacent(false)}
    <section style={{ color: '#f4f6fa' }}>
      <Code value={get('hereNumber')} x={w*0.5} y={h*0.744} diameter={d*1.28}/>
    </section>
    {adjacent(true)}
    <footer>
      <svg viewBox="0 0 134 26" width={w*0.13} height={h*0.067}>
        <path fill="#ff784b" d="M0 13L13 0Q14 15 8 21Z"/>
        <path fill="#ffad16" d="M14 0L27 13L19 21Q13 17 14 0Z"/>
        <path transform="translate(40 5) skewX(-13)" stroke="#2c3440" stroke-width="2.7" fill="none"
          d="M0 16V1L12 15V0M15 16L22 1H24L30 16M18 10H27M33 16V1L45 15V0M50 0V16M63 0L50 9M55 6L63 16M65 16L72 1H74L80 16M68 10H77M85 0V16"/>
      </svg>
    </footer>
  </>;
}

mount(Sign);
