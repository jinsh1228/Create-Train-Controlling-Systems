import { h, options, render } from 'preact';
import { useLayoutEffect, useState } from 'preact/hooks';

export function getClock() {
  if (globalThis.trainlcd?.clock) return globalThis.trainlcd.clock;
  const now = new Date();
  const hour = now.getHours(), minute = now.getMinutes(), second = now.getSeconds();
  return { source: 'pc', hour, minute, second,
    text: [hour, minute, second].map(value => String(value).padStart(2, '0')).join(':'),
    navigatorTicks: null, timeZone: globalThis.Intl?.DateTimeFormat?.().resolvedOptions?.().timeZone ?? null };
}

export function getLcd() {
  const lcd = globalThis.trainlcd;
  return {
    apiVersion: lcd?.apiVersion ?? 1,
    width: lcd?.width ?? 512,
    height: lcd?.height ?? 256,
    data: lcd?.data ?? {},
    train: lcd?.train ?? null,
    station: lcd?.station ?? null,
    facility: lcd?.facility ?? null,
    clock: getClock(),
  };
}

export function subscribe(listener) {
  const update = () => listener(getLcd());
  window.addEventListener('trainlcd:train', update);
  window.addEventListener('trainlcd:update', update);
  window.addEventListener('trainlcd:clock', update);
  window.addEventListener('trainlcd:station', update);
  window.addEventListener('trainlcd:facility', update);
  update();
  return () => {
    window.removeEventListener('trainlcd:train', update);
    window.removeEventListener('trainlcd:update', update);
    window.removeEventListener('trainlcd:clock', update);
    window.removeEventListener('trainlcd:station', update);
    window.removeEventListener('trainlcd:facility', update);
  };
}

export function useLcd() {
  const [lcd, setLcd] = useState(getLcd);
  useLayoutEffect(() => subscribe(setLcd), []);
  return lcd;
}

export function useTrain() {
  return useLcd().train;
}

export function useStation() {
  return useLcd().station;
}

export function useClock() {
  return useLcd().clock;
}

export function onTrainEvent(type, listener) {
  if (type !== 'arrival' && type !== 'departure') throw new Error('Use arrival or departure');
  const key = type === 'arrival' ? 'lastArrival' : 'lastDeparture';
  let previous = getLcd().train;
  return subscribe(({ train }) => {
    const event = train?.[key];
    if (event && previous?.id === train.id && event.sequence !== previous[key]?.sequence) listener(event, train);
    previous = train;
  });
}

export function mount(Component, root = document.getElementById('app')) {
  if (!root) throw new Error('LCD template needs an element with id="app"');
  options.debounceRendering = callback => setTimeout(callback, 0);
  render(h(Component), root);
  return () => render(null, root);
}

export function formatDistance(meters) {
  if (!Number.isFinite(meters)) return '—';
  return meters >= 1000 ? `${(meters / 1000).toFixed(1)} km` : `${Math.max(0, Math.round(meters))} m`;
}

export function formatDuration(seconds) {
  if (!Number.isFinite(seconds)) return '—';
  const total = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`;
}

export function useFacility() { return useLcd().facility; }
