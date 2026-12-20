// Sample several phases because the renderer's clock is independent of the world tick.
import { makeMock, PRESETS } from '../../web/preview/state.js';
const id = 'nankai-concourse';
const { screen } = PRESETS.find(item => item.id === id);
const { data, station } = makeMock({}, id);
Object.assign(station.entries[0], { standing: true, leaving: true });
const json = JSON.stringify({ ...data, docStation: station }).replaceAll('\\','\\\\').replaceAll("'", "\\'");
const panel = `{Screen:"${screen}",Data:'${json}',X:8f,Y:8f,Width:40f,Height:16f}`;
const setup = ['fill -5 -60 4 5 -52 4 minecraft:smooth_stone','clear @p',
  'setblock 0 -57 3 air', `setblock 0 -57 3 create_train_controlling_systems:train_lcd_base[facing=north]{Panels:[${panel}]}`];
const shots = Array.from({length: 7}, (_, i) => ({
  name: id + '-' + i, camera: [0.5,-58.12,2.43,0,0], wait: i ? 8 : 115,
}));
console.log(JSON.stringify({setup, shots}, null, 2));
