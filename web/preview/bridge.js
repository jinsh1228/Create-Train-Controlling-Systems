const viewport = globalThis.document?.currentScript?.dataset;
globalThis.trainlcd = { apiVersion: 1, width: Number(viewport?.width) || 512, height: Number(viewport?.height) || 256,
  data: {}, train: null, station: null };
let suppliedClock = null;
function updateClock() {
  const now = new Date();
  const hour = now.getHours(), minute = now.getMinutes(), second = now.getSeconds();
  const text = [hour, minute, second].map(value => String(value).padStart(2, '0')).join(':');
  const clock = suppliedClock ?? { source: 'pc', hour, minute, second, text, navigatorTicks: null,
    timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone };
  if (JSON.stringify(trainlcd.clock) === JSON.stringify(clock)) return;
  trainlcd.clock = clock;
  window.dispatchEvent(new CustomEvent('trainlcd:clock', { detail: trainlcd.clock }));
}
updateClock();
setInterval(updateClock, 100);
window.addEventListener('message', event => {
  if (event.origin !== location.origin || event.source !== parent || event.data?.type !== 'trainlcd-preview') return;
  trainlcd.data = event.data.data;
  trainlcd.train = event.data.train;
  trainlcd.station = event.data.station ?? null;
  suppliedClock = event.data.clock ?? null;
  updateClock();
  window.dispatchEvent(new CustomEvent('trainlcd:update', { detail: trainlcd.data }));
  window.dispatchEvent(new CustomEvent('trainlcd:train', { detail: trainlcd.train }));
  window.dispatchEvent(new CustomEvent('trainlcd:station', { detail: trainlcd.station }));
});
