import type { ComponentType } from 'preact';

export interface StationDoors {
  mode: 'all' | 'north' | 'east' | 'south' | 'west' | 'none';
  side: 'left' | 'right' | 'both' | 'none' | 'front' | 'rear' | null;
  source: 'live' | 'cached';
}

export interface Station {
  id: string | null;
  name: string | null;
  filter: string;
  resolved: boolean;
  doors: StationDoors | null;
}

/** Spellings of a station name, entered in the Create station block screen. A spelling nobody entered is null. */
export interface StationSpellings {
  kanji: string | null;
  kana: string | null;
  en: string | null;
}

export interface TrainEvent {
  sequence: number;
  gameTick: number;
  station: Station;
}

export interface Train {
  id: string;
  name: string;
  service: { source: 'createrailwaysnavigator'; id: string; name: string; color: string | null } | null;
  /** Railways Navigator's line of the running service; null without one. */
  line: { id: string; name: string; color: string | null } | null;
  /**
   * Where the train is signed for. `name` is Railways Navigator's terminus of the running service. `label` is the text to
   * show: the schedule's own destination (Create's Update Schedule Title instruction) when `custom` is true, else the
   * terminus under its Navigator tag name. Null without a schedule.
   */
  destination: { name: string; label: string; platform: string | null; custom: boolean } | null;
  /**
   * The stations the schedule signs the train as heading towards (the Set Direction Sign instruction), as typed but
   * without a trailing 方面: '川崎・横浜'. Null where the schedule sets none.
   */
  direction: string | null;
  display: { side: 'left' | 'right' | 'center' | null; travelSide: 'left' | 'right' | 'center' | null };
  status: 'at_station' | 'departing' | 'arriving' | 'travelling' | 'waiting_signal' | 'stopped' | 'stalled' | 'derailed';
  speedMps: number;
  speedKmh: number;
  signedSpeedMps: number;
  targetSpeedMps: number;
  maxSpeedMps: number;
  throttle: number;
  reversing: boolean;
  derailed: boolean;
  stalled: boolean;
  automated: boolean;
  forwardConductor: boolean;
  backwardConductor: boolean;
  carriageCount: number;
  lengthMeters: number;
  playerPassengers: number;
  currentStation: Station | null;
  nextStation: Station | null;
  lastArrival: TrainEvent | null;
  lastDeparture: TrainEvent | null;
  distanceMeters: number | null;
  arrivalSeconds: number | null;
  arrivalEstimateSource: 'create' | 'current_speed' | null;
  departureSeconds: number | null;
  signal: { waiting: boolean; distanceMeters: number | null; waitSeconds: number };
  schedule: {
    present: boolean;
    paused: boolean;
    completed: boolean;
    cyclic: boolean;
    automatic: boolean;
    state: 'pre_transit' | 'in_transit' | 'post_transit';
    entryIndex: number;
    title: string;
    stops: { entryIndex: number; filter: string; learnedTravelSeconds: number | null; outgoingColor?: string | null; doors: StationDoors | null }[];
    totalStops: number;
    truncated: boolean;
  };
  /**
   * Spellings of the stations this train names, keyed by the text used for them here: `Station.name`,
   * `destination.name`, or the `filter` of a schedule stop that matches exactly one station. Stations without a
   * spelling are absent.
   */
  stationNames: Record<string, StationSpellings>;
  carriage: { index: number; number: number; passengers: number; x: number; y: number; z: number; dimension: string };
  gameTick: number;
  dayTime: number;
  tickRate: number;
}

export interface Clock {
  source: 'createrailwaysnavigator' | 'minecraft' | 'pc';
  hour: number;
  minute: number;
  second: number;
  text: string;
  navigatorTicks: number | null;
  timeZone: string | null;
}

export interface Departure {
  trainId: string;
  name: string;
  /** Dispatch assignment, the schedule's destination text at this stop, or Navigator's, in that order. */
  destination: string | null;
  /** The schedule's direction at this stop, as `Train.direction`. */
  direction: string | null;
  service: string | null;
  serviceColor: string | null;
  platform: string | null;
  scheduledTime: string | null;
  departureTime: string | null;
  departureTick: number;
  cancelled: boolean;
  delayed: boolean;
}

export interface StationBoard {
  target: { key: string; label: string; platform: string };
  now: number;
  status: 'ok' | 'missing' | 'inactive' | 'error';
  entries: Departure[];
  /**
   * Spellings of the stations this board names, keyed by the text used for them here: `target.label`, an entry's
   * `destination`, `via` or `approach.stations`, or a station named in its `direction`. Stations without a spelling are absent.
   */
  stationNames: Record<string, StationSpellings>;
}

export interface Lcd<Data = Record<string, unknown>> {
  apiVersion: 1;
  /** CSS width: 512, or 512-2048 on a panel wider than 2:1 for screens with `<meta name="trainlcd-viewport" content="flexible">`. */
  width: number;
  /** CSS height: 256, or 256-2048 on a panel narrower than 2:1 for screens with that tag. */
  height: number;
  data: Data;
  train: Train | null;
  station: StationBoard | null;
  facility: Facility | null;
  clock: Clock;
}

declare global { var trainlcd: Lcd; }

export function getLcd<Data = Record<string, unknown>>(): Lcd<Data>;
export function subscribe(listener: (lcd: Lcd) => void): () => void;
export function useLcd<Data = Record<string, unknown>>(): Lcd<Data>;
export function useTrain(): Train | null;
export function useStation(): StationBoard | null;
export function getClock(): Clock;
export function useClock(): Clock;
export function onTrainEvent(type: 'arrival' | 'departure', listener: (event: TrainEvent, train: Train) => void): () => void;
export function mount(component: ComponentType, root?: Element): () => void;
export function formatDistance(meters: number | null | undefined): string;
export function formatDuration(seconds: number | null | undefined): string;

/** Server-owned diagnostics of the stationary accelerator control LCD. */
export interface Facility { machines: Array<Record<string, unknown>>; tick: number; selected?: number; mapSvg?: string; error?: string; editable?: boolean; }
export function useFacility(): Facility | null;
