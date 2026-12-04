// Test hand: deal sample opening hands from a deck, and the exact odds of
// seeing a card (or a group of cards) by a given turn.
// Port: OnePieceTCG/OnePieceTCG/DeckBuilding/HandOdds.swift — keep the two in
// step. Tests: handOdds.test.ts ↔ OnePieceTCGTests/HandOddsTests.swift.
//
// Rules used (official One Piece Card Game rules):
//  - each player draws 5 cards and may mulligan once: the whole hand goes
//    back, the deck is shuffled and 5 new cards are drawn;
//  - then Life cards (the Leader's life, usually 5) are placed from the top
//    of the deck, face down;
//  - the player going first doesn't draw on their first turn; afterwards each
//    player draws 1 card at the start of each of their turns.
//
// The odds are exact (hypergeometric), not simulated. Life cards are a
// random part of the deck nobody sees, so they don't change the chance of
// seeing a card among the cards you do see.
//
// The simulator uses a seeded shuffle (mulberry32 + Fisher–Yates) so tests on
// both platforms get the same hands from the same seed.

export const OPENING_HAND_SIZE = 5;
/** The last turn the simulator and the odds table go to. */
export const LAST_TURN = 3;
/** Life cards set aside when the Leader's life isn't known. */
export const DEFAULT_LIFE = 5;

/** Binomial coefficient C(n, k) as a float (exact up to 2^53, plenty for a 50-card deck). */
export function choose(n: number, k: number): number {
  if (k < 0 || n < 0 || k > n) return 0;
  const m = Math.min(k, n - k);
  let r = 1;
  for (let i = 1; i <= m; i++) r = (r * (n - m + i)) / i;
  return Math.round(r);
}

/**
 * Chance of at least one of `hits` copies among `seen` cards drawn from a
 * deck of `deckSize`: 1 − C(N−K, n) / C(N, n). `seen` is capped at the deck size.
 */
export function chanceAtLeastOne(deckSize: number, hits: number, seen: number): number {
  if (deckSize <= 0 || hits <= 0 || seen <= 0) return 0;
  const n = Math.min(seen, deckSize);
  const k = Math.min(hits, deckSize);
  // C(N−K, n) / C(N, n) as a product, which stays exact for small decks.
  let miss = 1;
  for (let i = 0; i < n; i++) miss *= Math.max(0, deckSize - k - i) / (deckSize - i);
  return 1 - miss;
}

/**
 * Same, when the player mulligans any opening hand without a hit: a hit in
 * the first 5 cards, or else a hit in the `seen` cards after the redraw.
 */
export function chanceWithMulligan(deckSize: number, hits: number, seen: number): number {
  const opening = chanceAtLeastOne(deckSize, hits, OPENING_HAND_SIZE);
  return opening + (1 - opening) * chanceAtLeastOne(deckSize, hits, seen);
}

/**
 * Cards in hand (not counting cards played) by `turn`: 0 is the opening
 * hand, 1–3 are the player's own turns. Going first skips the turn-1 draw.
 */
export function cardsSeen(turn: number, goingFirst: boolean): number {
  const draws = goingFirst ? Math.max(0, turn - 1) : Math.max(0, turn);
  return OPENING_HAND_SIZE + draws;
}

export interface OddsRow {
  /** 0 = opening hand, then turns 1–3. */
  turn: number;
  label: string;
  seen: number;
  noMulligan: number;
  withMulligan: number;
}

/** Odds of at least one hit in the opening hand and by turns 1–3. */
export function oddsTable(deckSize: number, hits: number, goingFirst: boolean): OddsRow[] {
  const rows: OddsRow[] = [];
  for (let turn = 0; turn <= LAST_TURN; turn++) {
    const seen = cardsSeen(turn, goingFirst);
    rows.push({
      turn,
      label: turn === 0 ? 'Opening hand' : `By turn ${turn}`,
      seen,
      noMulligan: chanceAtLeastOne(deckSize, hits, seen),
      withMulligan: chanceWithMulligan(deckSize, hits, seen),
    });
  }
  return rows;
}

/** "35.3%": one decimal, so close odds are told apart; "0%" and "100%" exactly. */
export function formatOdds(chance: number): string {
  if (chance <= 0) return '0%';
  if (chance >= 1) return '100%';
  return `${(Math.round(chance * 1000) / 10).toFixed(1)}%`;
}

// ---------- Groups ----------

/** What the groups read from a card. */
export interface OddsCard {
  id: string;
  cost: number | null;
  effect: string | null;
}

export type OddsGroup = 'cost2' | 'cost1to2' | 'searcher';

export const ODDS_GROUPS: Array<{ id: OddsGroup; name: string }> = [
  { id: 'cost2', name: 'Any 2-cost' },
  { id: 'cost1to2', name: 'Any 1–2 cost' },
  { id: 'searcher', name: 'Any searcher' },
];

/** "Look at 5 cards from the top of your deck…": the card digs for others. */
export function isSearcher(card: Pick<OddsCard, 'effect'>): boolean {
  return /look at (up to )?\d+ cards? from the top of your deck/i.test(card.effect ?? '');
}

export function inGroup(group: OddsGroup, card: OddsCard): boolean {
  switch (group) {
    case 'cost2':
      return card.cost === 2;
    case 'cost1to2':
      return card.cost === 1 || card.cost === 2;
    case 'searcher':
      return isSearcher(card);
  }
}

/** Copies in the deck of the cards that pass `test`. */
export function copiesWhere<C extends OddsCard>(lines: Array<{ card: C; count: number }>, test: (card: C) => boolean): number {
  return lines.reduce((sum, l) => sum + (test(l.card) ? l.count : 0), 0);
}

// ---------- Simulator ----------

/** Seeded random numbers in [0, 1) (mulberry32). Same sequence as the iOS app's. */
export function seededRandom(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** A shuffled copy (Fisher–Yates). */
export function shuffled<T>(items: readonly T[], random: () => number): T[] {
  const out = [...items];
  for (let i = out.length - 1; i > 0; i--) {
    const j = Math.floor(random() * (i + 1));
    [out[i], out[j]] = [out[j], out[i]];
  }
  return out;
}

/** One entry per copy, card IDs sorted, so a seed always gives the same deck order. */
export function expandDeck(cards: Record<string, number>): string[] {
  return Object.keys(cards)
    .sort()
    .flatMap((id) => Array<string>(Math.max(0, cards[id])).fill(id));
}

export interface TestHand {
  /** The shuffled deck, top first. */
  order: string[];
  goingFirst: boolean;
  /** Life cards set aside after the opening hand. */
  life: number;
  mulliganed: boolean;
  /** 0 = opening hand, then turns 1–3. */
  turn: number;
}

export function dealHand(cards: Record<string, number>, random: () => number, goingFirst: boolean, life = DEFAULT_LIFE): TestHand {
  return { order: shuffled(expandDeck(cards), random), goingFirst, life, mulliganed: false, turn: 0 };
}

/** The one mulligan: only before the first turn. */
export function canMulligan(hand: TestHand): boolean {
  return !hand.mulliganed && hand.turn === 0;
}

/** Puts the hand back, shuffles the whole deck and draws 5 new cards. */
export function mulligan(hand: TestHand, random: () => number): TestHand {
  if (!canMulligan(hand)) return hand;
  return { ...hand, order: shuffled(hand.order, random), mulliganed: true };
}

export function canDraw(hand: TestHand): boolean {
  return hand.turn < LAST_TURN;
}

/** Moves to the next turn (going first, turn 1 draws nothing). */
export function nextTurn(hand: TestHand): TestHand {
  return canDraw(hand) ? { ...hand, turn: hand.turn + 1 } : hand;
}

/** Cards drawn so far: the opening hand, then the draws, which come after the Life cards. */
export function handCards(hand: TestHand): { opening: string[]; drawn: string[] } {
  const opening = hand.order.slice(0, OPENING_HAND_SIZE);
  const draws = cardsSeen(hand.turn, hand.goingFirst) - OPENING_HAND_SIZE;
  const start = Math.min(hand.order.length, OPENING_HAND_SIZE + hand.life);
  return { opening, drawn: hand.order.slice(start, start + draws) };
}

/** A fresh random seed for a new hand. */
export function randomSeed(): number {
  return Math.floor(Math.random() * 4294967296);
}
