// Generate -PdocShots input from the same timetable examples as the browser preview.
import { makeMock, PRESETS } from '../../web/preview/state.js';
const shots = [];
for (const preset of ['jre-led','jrw-led','jrw-led-notices','jrw-led-leaving','jrw-led-approach','jre-led-platform','jrw-printed','jre-led-platform-printed','printed-jre']) {
  const empty = preset === 'printed-jre';
  const split = empty || preset.endsWith('-printed');
  const east = empty || preset.startsWith('jre-led-platform');
  const example = split ? east ? 'jre-led-platform' : 'jrw-led' : preset;
  const { screen } = PRESETS.find(item => item.id === example);
  const { data, station } = makeMock({}, example);
  if (empty) station.entries = [];
  function panel(x, y, w, h, part) {
    const json = JSON.stringify({ ...data, part, docStation: station }).replaceAll('\\','\\\\').replaceAll("'", "\\'");
    return `{Screen:"${screen}",Data:'${json}',X:${x}f,Y:${y}f,Width:${w}f,Height:${h}f,Printed:${part === 'sign' ? 1 : 0}b}`;
  }
  const panels = !split ? [panel(8, 8, east ? 48 : 32, east ? 12 : 16)]
    : east ? [panel(8,13.5,48,6,'sign'), panel(9.25,7.375,40,6.25,'led')]
    : [panel(8,13.875,46,5.75,'sign'), panel(8,5.5,46,10,'led')];
  const color = east ? 'gray' : 'black';
  const frame = split ? `Material:{Name:"minecraft:${color}_concrete"},Item:{id:"minecraft:${color}_concrete",count:1},` : '';
  const name = preset.replace('jrw-led-approach','jrw-approach');
  shots.push({ name, output: 'docs/train-lcd/images/'+name+'.png',
    commands: ['setblock 0 -57 3 air', `setblock 0 -57 3 create_train_controlling_systems:train_lcd_base[facing=north]{${frame}Panels:[${panels}]}`],
    camera: [0.5,-58.12,east || split ? 2.20 : 2.61,0,0], wait: preset === 'jrw-led-notices' ? 70 : shots.length ? 50 : 115 });
}
console.log(JSON.stringify({setup:['fill -5 -60 4 5 -52 4 minecraft:smooth_stone','clear @p'],shots},null,2));
