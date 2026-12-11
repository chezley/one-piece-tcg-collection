// Deck health check: grades a deck's shape (cost curve, counters, Triggers,
// Blockers, card types) and compares it with the average published
// tournament decklist for the same Leader (top-8 lists when there are any).
// The benchmark is built from tournaments.json, which the app already
// downloads for the Tournaments tab, so the data pipeline doesn't change.
// Port: OnePieceTCG/OnePieceTCG/DeckBuilding/DeckHealth.swift — keep the two
// in step. Tests: deckHealth.test.ts ↔ OnePieceTCGTests/DeckHealthTests.swift.
import type { TournamentEvent } from './tournaments';

/** The card fields the health check reads. */
export interface HealthCard {
  id: string;
  category: string | null;
  cost: number | null;
  counter: number | null;
  trigger: string | null;
  effect: string | null;
}

/** Highest cost with its own bar; dearer cards count in this last bar ("10+"). */
export const CURVE_MAX = 10;
/** A list counts as "top 8" when it placed this high or better. */
export const TOP_CUT = 8;

/**
 * How far the deck may be from the benchmark before a note is shown. One
 * place for every threshold, so they are easy to tune (same values on iOS).
 */
export const THRESHOLDS = {
  /** Total counter value, in counter points. */
  counterTotal: 3000,
  /** Copies of +1000 or of +2000 counter cards. */
  counterCards: 3,
  /** Copies of cards without a counter. */
  noCounter: 4,
  triggers: 3,
  blockers: 3,
  characters: 4,
  events: 4,
  stages: 2,
  /** Average cost of the main deck. */
  averageCost: 0.5,
} as const;

export interface DeckMetrics {
  /** Main-deck cards counted (cards missing from the catalog are skipped). */
  cards: number;
  /** Copies per cost, index 0…CURVE_MAX (the last holds CURVE_MAX and up). */
  curve: number[];
  /** Average cost of cards that have one; 0 for an empty deck. */
  averageCost: number;
  counterTotal: number;
  counter1000: number;
  counter2000: number;
  noCounter: number;
  triggers: number;
  blockers: number;
  characters: number;
  events: number;
  stages: number;
}

export type MetricKey = Exclude<keyof DeckMetrics, 'curve'>;

/** Whether the card has the [Blocker] keyword itself (not "gains [Blocker]"). */
export function isBlocker(card: HealthCard): boolean {
  return /(^|\n)\s*\[Blocker\]/.test(card.effect ?? '');
}

export function hasTrigger(card: HealthCard): boolean {
  return (card.trigger ?? '').trim().length > 0;
}

/** Metrics of one main deck (card ID → copies). Unknown cards are skipped. */
export function deckMetrics(cards: Record<string, number>, lookup: (id: string) => HealthCard | undefined): DeckMetrics {
  const m: DeckMetrics = {
    cards: 0,
    curve: Array(CURVE_MAX + 1).fill(0),
    averageCost: 0,
    counterTotal: 0,
    counter1000: 0,
    counter2000: 0,
    noCounter: 0,
    triggers: 0,
    blockers: 0,
    characters: 0,
    events: 0,
    stages: 0,
  };
  let costSum = 0;
  let costed = 0;
  for (const id of Object.keys(cards).sort()) {
    const n = cards[id];
    const card = lookup(id);
    if (!card || n <= 0) continue;
    m.cards += n;
    if (card.cost !== null) {
      m.curve[Math.min(Math.max(card.cost, 0), CURVE_MAX)] += n;
      costSum += card.cost * n;
      costed += n;
    }
    const counter = card.counter ?? 0;
    m.counterTotal += counter * n;
    if (counter === 1000) m.counter1000 += n;
    else if (counter === 2000) m.counter2000 += n;
    else if (counter === 0) m.noCounter += n;
    if (hasTrigger(card)) m.triggers += n;
    if (isBlocker(card)) m.blockers += n;
    if (card.category === 'Character') m.characters += n;
    else if (card.category === 'Event') m.events += n;
    else if (card.category === 'Stage') m.stages += n;
  }
  m.averageCost = costed > 0 ? costSum / costed : 0;
  return m;
}

/** Field-by-field mean of several decks' metrics; null when there are none. */
export function averageMetrics(all: DeckMetrics[]): DeckMetrics | null {
  if (all.length === 0) return null;
  const mean = (f: (m: DeckMetrics) => number) => all.reduce((s, m) => s + f(m), 0) / all.length;
  return {
    cards: mean((m) => m.cards),
    curve: Array.from({ length: CURVE_MAX + 1 }, (_, i) => mean((m) => m.curve[i])),
    averageCost: mean((m) => m.averageCost),
    counterTotal: mean((m) => m.counterTotal),
    counter1000: mean((m) => m.counter1000),
    counter2000: mean((m) => m.counter2000),
    noCounter: mean((m) => m.noCounter),
    triggers: mean((m) => m.triggers),
    blockers: mean((m) => m.blockers),
    characters: mean((m) => m.characters),
    events: mean((m) => m.events),
    stages: mean((m) => m.stages),
  };
}

export interface Benchmark {
  metrics: DeckMetrics;
  /** Decklists averaged. */
  lists: number;
  /** True when only top-8 lists were used; false when the Leader has none and every list was. */
  topCut: boolean;
}

/**
 * Average metrics of the published decklists for `leaderId`: the top-8 lists
 * when there are any, else every list. Null when the Leader has no lists.
 */
export function benchmark(
  events: TournamentEvent[],
  leaderId: string,
  lookup: (id: string) => HealthCard | undefined,
): Benchmark | null {
  const lists = events.flatMap((e) => e.standings).filter((s) => s.leader === leaderId && s.cards && Object.keys(s.cards).length > 0);
  if (lists.length === 0) return null;
  const top = lists.filter((s) => s.place >= 1 && s.place <= TOP_CUT);
  const used = top.length > 0 ? top : lists;
  const metrics = averageMetrics(used.map((s) => deckMetrics(s.cards!, lookup)))!;
  return { metrics, lists: used.length, topCut: top.length > 0 };
}

/** Rounds to one decimal and drops a trailing ".0": 8.5, 9. */
export function formatOne(x: number): string {
  const r = Math.round(x * 10) / 10;
  return Number.isInteger(r) ? String(r) : r.toFixed(1);
}

/** Whole number with thousands separators: 14,000. */
export function formatThousands(x: number): string {
  const r = Math.round(Math.abs(x));
  const digits = String(r).replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return x < 0 && r > 0 ? `-${digits}` : digits;
}

interface NoteSpec {
  key: MetricKey;
  threshold: number;
  /** "+1000 counter cards" — what is counted. */
  noun: string;
}

const NOTE_SPECS: NoteSpec[] = [
  { key: 'counter1000', threshold: THRESHOLDS.counterCards, noun: '+1000 counter cards' },
  { key: 'counter2000', threshold: THRESHOLDS.counterCards, noun: '+2000 counter cards' },
  { key: 'noCounter', threshold: THRESHOLDS.noCounter, noun: 'cards without a counter' },
  { key: 'triggers', threshold: THRESHOLDS.triggers, noun: 'Trigger cards' },
  { key: 'blockers', threshold: THRESHOLDS.blockers, noun: 'Blockers' },
  { key: 'characters', threshold: THRESHOLDS.characters, noun: 'Characters' },
  { key: 'events', threshold: THRESHOLDS.events, noun: 'Events' },
  { key: 'stages', threshold: THRESHOLDS.stages, noun: 'Stages' },
];

/**
 * Plain-language notes where the deck is far from the benchmark, biggest
 * gaps in counter first, then the order of `NOTE_SPECS`. Empty when the deck
 * is close everywhere.
 */
export function healthNotes(deck: DeckMetrics, bench: Benchmark): string[] {
  const avg = bench.metrics;
  const ref = bench.topCut ? 'the average top-8 list' : 'the average tournament list';
  const notes: string[] = [];

  const counterGap = deck.counterTotal - avg.counterTotal;
  if (Math.abs(counterGap) >= THRESHOLDS.counterTotal) {
    notes.push(
      `You run ${formatThousands(Math.abs(counterGap))} ${counterGap < 0 ? 'less' : 'more'} counter than ${ref} (avg ${formatThousands(Math.round(avg.counterTotal / 100) * 100)}).`,
    );
  }
  const costGap = deck.averageCost - avg.averageCost;
  if (deck.cards > 0 && Math.abs(costGap) >= THRESHOLDS.averageCost) {
    notes.push(
      `Your curve is ${costGap > 0 ? 'higher' : 'lower'} than ${ref}: average cost ${formatOne(deck.averageCost)} vs ${formatOne(avg.averageCost)}.`,
    );
  }
  for (const spec of NOTE_SPECS) {
    const gap = deck[spec.key] - avg[spec.key];
    if (Math.abs(gap) < spec.threshold) continue;
    notes.push(`You run ${Math.round(Math.abs(gap))} ${gap < 0 ? 'fewer' : 'more'} ${spec.noun} than ${ref} (avg ${formatOne(avg[spec.key])}).`);
  }
  return notes;
}

/** Label of a curve bar: "0" … "9", "10+". */
export function curveLabel(index: number): string {
  return index === CURVE_MAX ? `${CURVE_MAX}+` : String(index);
}

/** Rows of the metrics table, in display order. */
export const METRIC_ROWS: Array<{ key: MetricKey; label: string; thousands?: boolean }> = [
  { key: 'counterTotal', label: 'Total counter', thousands: true },
  { key: 'counter1000', label: '+1000 counter cards' },
  { key: 'counter2000', label: '+2000 counter cards' },
  { key: 'noCounter', label: 'No-counter cards' },
  { key: 'triggers', label: 'Trigger cards' },
  { key: 'blockers', label: 'Blockers' },
  { key: 'characters', label: 'Characters' },
  { key: 'events', label: 'Events' },
  { key: 'stages', label: 'Stages' },
  { key: 'averageCost', label: 'Average cost' },
];

/** A metric's value as the table shows it. */
export function formatMetric(key: MetricKey, value: number): string {
  return key === 'counterTotal' ? formatThousands(value) : formatOne(value);
}
