import { boardFor } from '../departures/board.js';

export function concourseBoard(data, station, count) {
  const board = boardFor(data, station, count);
  return { ...board, rows: board.rows.map((row, index) => ({
    ...row,
    // The server sends one row per train, in display order. Its predicted departure tick can change each update.
    key: station.entries[index].trainId ?? row.key,
    blinking: row.leaving && row.state !== 'cancelled',
  })) };
}
