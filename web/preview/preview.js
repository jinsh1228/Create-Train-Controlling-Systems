import { makeMock, PRESETS, SAMPLE_CLOCK, SCREEN_NAMES } from './state.js';

const select = document.getElementById('screen');
const preview = document.getElementById('preview');
const frame = document.getElementById('frame');
const viewport = document.getElementById('viewport');
const scenario = document.getElementById('scenario');
const clock = document.getElementById('clock');
const editor = document.getElementById('data');
const error = document.getElementById('error');
const initial = await (await fetch('/mock.json')).json();
editor.value = JSON.stringify(makeMock(initial, 'moving'), null, 2);
for (const group of [...new Set(PRESETS.map(preset => preset.group))]) {
  const options = document.createElement('optgroup');
  options.label = group;
  options.append(...PRESETS.filter(preset => preset.group === group).map(preset => new Option(preset.label, preset.id)));
  scenario.append(options);
}

function apply() {
  try {
    const value = JSON.parse(editor.value);
    if (!value.data || Array.isArray(value.data) || typeof value.data !== 'object'
        || !(value.train === null || (typeof value.train === 'object' && !Array.isArray(value.train)))) {
      throw new Error('data はオブジェクト、train はオブジェクトまたは null を指定してください。');
    }
    if (value.station != null && (typeof value.station !== 'object' || Array.isArray(value.station))) {
      throw new Error('station はオブジェクトまたは null を指定してください。');
    }
    if (value.clock != null && (typeof value.clock !== 'object' || Array.isArray(value.clock)
        || !Number.isInteger(value.clock.hour) || value.clock.hour < 0 || value.clock.hour > 23
        || !Number.isInteger(value.clock.minute) || value.clock.minute < 0 || value.clock.minute > 59
        || !Number.isInteger(value.clock.second) || value.clock.second < 0 || value.clock.second > 59
        || typeof value.clock.text !== 'string')) {
      throw new Error('clock は時・分・秒と text を持つオブジェクト、または null を指定してください。');
    }
    clock.value = value.clock == null ? 'pc' : JSON.stringify(value.clock) === JSON.stringify(SAMPLE_CLOCK) ? 'sample' : 'json';
    preview.contentWindow.postMessage({ type: 'trainlcd-preview', ...value }, location.origin);
    error.textContent = '';
  } catch (exception) { error.textContent = exception.message; }
}

// The option is the size a flexible screen gets; a fixed screen stays 512 × 256 and the frame shows its black bars.
const size = () => viewport.value.split('x').map(Number);
function show() {
  const [width, height] = size();
  frame.style.width = `${width}px`;
  frame.style.height = `${height}px`;
  preview.src = `/screen?id=${encodeURIComponent(select.value)}&width=${width}&height=${height}`;
}
async function refresh() {
  const selected = select.value;
  const ids = await (await fetch('/screens')).json();
  select.replaceChildren(...ids.map(id => new Option(SCREEN_NAMES[id] ? `${SCREEN_NAMES[id]} (${id})` : id, id)));
  if (ids.includes(selected)) select.value = selected;
  if (select.value) show();
}
select.onchange = show;
viewport.onchange = show;
preview.onload = () => {
  preview.style.width = `${preview.contentWindow.trainlcd?.width ?? 512}px`;
  preview.style.height = `${preview.contentWindow.trainlcd?.height ?? 256}px`;
  preview.title = `${size().join(' × ')} LCD プレビュー`;
  apply();
};
document.getElementById('apply').onclick = apply;
scenario.onchange = () => {
  const preset = PRESETS.find(preset => preset.id === scenario.value);
  if (preset.screen) select.value = preset.screen;
  else if (select.value === 'create_train_controlling_systems:departures') select.value = 'create_train_controlling_systems:welcome';
  editor.value = JSON.stringify(makeMock(initial, preset.id, select.value), null, 2);
  show();
};
clock.onchange = () => {
  try {
    const value = JSON.parse(editor.value);
    if (clock.value === 'sample') value.clock = { ...SAMPLE_CLOCK };
    else delete value.clock;
    editor.value = JSON.stringify(value, null, 2);
    apply();
  } catch (exception) { error.textContent = exception.message; }
};
const events = new EventSource('/events');
events.onmessage = event => {
  const update = JSON.parse(event.data);
  if (update.type === 'error') error.textContent = update.message;
  else refresh().catch(exception => { error.textContent = exception.message; });
};
events.onerror = () => { error.textContent = '開発サーバーとの接続が切れました。npm run dev を確認してください。'; };
await refresh();
