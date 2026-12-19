const text = value => typeof value === 'string' && value.trim() ? value.trim() : null;

function approachOf(approach) {
  const stations = Array.isArray(approach?.stations) ? approach.stations.map(text).filter(Boolean) : [];
  if (!stations.length) return null;
  const position = typeof approach.position === 'number' && approach.position >= 0 && approach.position <= stations.length
    ? approach.position : null;
  return { stations, position };
}

/**
 * This board's own station as passengers read it: the kanji entered at the station block, else the Navigator tag's name
 * (a tag gathers its platforms under one name) or the Create station name.
 */
export function hereName(data = {}, station = null) {
  const label = text(station?.target?.label) ?? text(data?.station?.value);
  return text(station?.stationNames?.[label]?.kanji) ?? label;
}

/** Presentation only: order and clock times come from the station data source. `count` is the rows that fit. */
export function boardFor(data = {}, station = null, count = 4) {
  const target = data.station;
  const configured = text(target?.value) && (target.kind === 'name' || (target.kind === 'tag' && text(target.platform)));
  const title = configured ? hereName(data, station) : '発車案内';
  let state = !configured ? 'unconfigured' : !station ? 'loading' : station.status;
  if (!['unconfigured', 'loading', 'ok', 'missing', 'inactive', 'error'].includes(state)) state = 'error';
  const entries = state === 'ok' && Array.isArray(station.entries) ? station.entries.slice(0, count) : [];
  if (state === 'ok' && !entries.length) state = 'empty';
  const rows = entries.map(entry => {
    const predicted = text(entry.departureTime), scheduled = text(entry.scheduledTime);
    return {
      key: `${entry.trainId}:${entry.departureTick}`,
      time: predicted ?? scheduled ?? '—',
      scheduled: entry.delayed && predicted && scheduled !== predicted ? scheduled : null,
      name: text(entry.name),
      destination: text(entry.destination) ?? '—',
      // The stations the train's schedule signs it for from this stop on, when it sets any.
      direction: text(entry.direction),
      service: text(entry.service) ?? '—',
      serviceColor: text(entry.serviceColor),
      // Set on a type in the dispatch plans: shown as set (LCD colour, and the LED one when chosen), not picked by the board.
      serviceColorSet: entry.serviceColorSet === true,
      serviceLedColor: text(entry.serviceLedColor),
      platform: text(entry.platform) ?? '—',
      state: entry.cancelled ? 'cancelled' : entry.delayed ? 'delayed' : 'scheduled',
      // Navigator's line, carriage count, later stops and the train's place among earlier stops, when known.
      line: text(entry.line?.name) ? { name: text(entry.line.name), color: text(entry.line.color) } : null,
      carriages: Number.isInteger(entry.carriages) && entry.carriages > 0 ? entry.carriages : null,
      via: Array.isArray(entry.via) ? entry.via.map(text).filter(Boolean) : [],
      approach: approachOf(entry.approach),
      // Where the train is about this stop, as the server reads it: on its last stretch in, standing at the platform,
      // and with its departure melody and broadcast playing (all its stop when the station has none).
      arriving: entry.arriving === true,
      standing: entry.standing === true,
      leaving: entry.leaving === true,
    };
  });
  return { title, state, rows };
}
