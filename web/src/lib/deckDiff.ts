// Deck diff: compares a deck with the published tournament decklists for the
// same Leader. Finds the closest lists by card overlap (sum over cards of the
// smaller copy count), lists the changes that turn the deck into one of them
// ("+2 Card A, −3 Card B") and the staples of the Leader's top lists that the
// deck doesn't run. Built from tournaments.json, which the app already loads.
// Port: OnePieceTCG/OnePieceTCG/DeckBuilding/DeckDiff.swift — keep the two in
// step. Tests: deckDiff.test.ts ↔ OnePieceTCGTests/DeckDiffTests.swift.
import { addableCopies, type DeckCard } from './deckRules';
import { TOP_CUT } from './deckHealth';
import { placeLabel, type TournamentEvent, type TournamentStanding } from './tournaments';

/** A card is a staple when at least this share of the Leader's top lists play it. */
export const STAPLE_SHARE = 0.8;

/** A published list the deck can be compared with. */
export interface ReferenceList {
  event: TournamentEvent;
  standing: TournamentStanding;
  /** Cards the deck and the list share: sum over cards of the smaller copy count. */
  overlap: number;
}

/** One change that moves the deck toward a list: add (`delta` > 0) or cut copies. */
export interface DiffLine {
  id: string;
  /** Copies to add (positive) or cut (negative). */
  delta: number;
  /** Copies in the deck now. */
  ours: number;
  /** Copies in the list. */
  theirs: number;
}

export interface Staple {
  id: string;
  /** Share of the top lists that play it, 0…1. */
  share: number;
  /** Copies to add: the average copies in the lists that play it, rounded, 1…4. */
  copies: number;
}

/** Sum over cards of min(copies in a, copies in b). */
export function overlap(a: Record<string, number>, b: Record<string, number>): number {
  let sum = 0;
  for (const id of Object.keys(a)) sum += Math.max(0, Math.min(a[id], b[id] ?? 0));
  return sum;
}

/** Every placing with a published list for `leaderId`. */
function listsFor(events: TournamentEvent[], leaderId: string): Array<{ event: TournamentEvent; standing: TournamentStanding }> {
  return events.flatMap((event) =>
    event.standings
      .filter((s) => s.leader === leaderId && s.cards && Object.keys(s.cards).length > 0)
      .map((standing) => ({ event, standing })),
  );
}

/**
 * The Leader's published lists, closest to the deck first: most overlap, then
 * the newer event, then the better placing, then event ID (stable order).
 */
export function closestLists(events: TournamentEvent[], leaderId: string, cards: Record<string, number>): ReferenceList[] {
  return listsFor(events, leaderId)
    .map(({ event, standing }) => ({ event, standing, overlap: overlap(cards, standing.cards!) }))
    .sort(
      (a, b) =>
        b.overlap - a.overlap ||
        b.event.date.localeCompare(a.event.date) ||
        a.standing.place - b.standing.place ||
        a.event.id.localeCompare(b.event.id),
    );
}

/**
 * Changes that turn `cards` into `list`: additions first, then cuts, each
 * biggest change first, ties by card ID. Empty when they match.
 */
export function deckDiff(cards: Record<string, number>, list: Record<string, number>): DiffLine[] {
  const ids = [...new Set([...Object.keys(cards), ...Object.keys(list)])];
  const lines = ids
    .map((id) => {
      const ours = Math.max(0, cards[id] ?? 0);
      const theirs = Math.max(0, list[id] ?? 0);
      return { id, delta: theirs - ours, ours, theirs };
    })
    .filter((l) => l.delta !== 0);
  const adds = lines.filter((l) => l.delta > 0).sort((a, b) => b.delta - a.delta || a.id.localeCompare(b.id));
  const cuts = lines.filter((l) => l.delta < 0).sort((a, b) => a.delta - b.delta || a.id.localeCompare(b.id));
  return [...adds, ...cuts];
}

/**
 * The Leader's top lists: its top-8 lists when there are any, else every list
 * (the same lists the health check averages).
 */
export function topLists(events: TournamentEvent[], leaderId: string): TournamentStanding[] {
  const lists = listsFor(events, leaderId).map((l) => l.standing);
  const top = lists.filter((s) => s.place >= 1 && s.place <= TOP_CUT);
  return top.length > 0 ? top : lists;
}

/**
 * Cards played in at least `share` of the Leader's top lists, most played
 * first, ties by card ID. Empty when the Leader has no lists.
 */
export function staples(events: TournamentEvent[], leaderId: string, share: number = STAPLE_SHARE): Staple[] {
  const lists = topLists(events, leaderId);
  if (lists.length === 0) return [];
  const played = new Map<string, { lists: number; copies: number }>();
  for (const s of lists) {
    for (const [id, n] of Object.entries(s.cards!)) {
      if (n <= 0) continue;
      const p = played.get(id) ?? { lists: 0, copies: 0 };
      played.set(id, { lists: p.lists + 1, copies: p.copies + n });
    }
  }
  // Compare whole lists (with a little slack) so 4 of 5 counts as 80% despite floating point.
  const needed = share * lists.length - 1e-9;
  return [...played.entries()]
    .filter(([, p]) => p.lists >= needed)
    .map(([id, p]) => ({ id, share: p.lists / lists.length, copies: Math.min(4, Math.max(1, Math.round(p.copies / p.lists))) }))
    .sort((a, b) => b.share - a.share || a.id.localeCompare(b.id));
}

/** Staples of the Leader's top lists that the deck doesn't run at all. */
export function missingStaples(
  events: TournamentEvent[],
  leaderId: string,
  cards: Record<string, number>,
  share: number = STAPLE_SHARE,
): Staple[] {
  return staples(events, leaderId, share).filter((s) => (cards[s.id] ?? 0) <= 0);
}

/** "+2 Name" or "−3 Name" (with a real minus sign). */
export function changeLabel(delta: number, name: string): string {
  return `${delta > 0 ? '+' : '−'}${Math.abs(delta)} ${name}`;
}

/**
 * How many copies applying the change would actually move under the deck
 * rules: for an addition, as many as fit (copy limit, 50 cards, colors; 0 when
 * none can be added or the card is unknown); for a cut, up to the copies in
 * the deck.
 */
export function applicableCopies(
  line: Pick<DiffLine, 'id' | 'delta'>,
  card: DeckCard | undefined,
  counts: Record<string, number>,
  leader: DeckCard | null,
): number {
  if (line.delta < 0) return Math.min(-line.delta, counts[line.id] ?? 0);
  if (!card || line.delta === 0) return 0;
  return addableCopies(card, counts, leader, line.delta);
}

/** "Treasure Cup Sofia · 1st · 2026-11-01" — which list a diff is against. */
export function listLabel(list: Pick<ReferenceList, 'event' | 'standing'>): string {
  return `${list.event.name} · ${placeLabel(list.standing.place)} · ${list.event.date}`;
}
