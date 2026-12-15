import type { Grading } from './grading';
// Data shapes shared by the whole site. They mirror the native apps' models
// (OnePieceTCG/OnePieceTCG/Models, android/.../data/model).

export type Category = 'Leader' | 'Character' | 'Event' | 'Stage';

export const CATEGORIES: Category[] = ['Leader', 'Character', 'Event', 'Stage'];
export const MAIN_DECK_CATEGORIES: Category[] = ['Character', 'Event', 'Stage'];

/** The six card colors, in the order the official card list uses. */
export const COLORS = ['Red', 'Green', 'Blue', 'Purple', 'Black', 'Yellow'] as const;
export type CardColor = (typeof COLORS)[number];

export interface Card {
  id: string;
  name: string;
  set: string;
  rarity: string;
  category: Category | string;
  colors: string[];
  /** Play cost; null for Leaders (they have `life`). */
  cost: number | null;
  life: number | null;
  power: number | null;
  counter: number | null;
  attribute: string | null;
  traits: string[];
  effect: string | null;
  trigger: string | null;
  image: string | null;
  variants: string[];
  /**
   * Rarity code of each alt art (`OP01-016_p4` → "SP"): SP, TR, JDG, STP,
   * PRE, CS, UP, MR (manga rare, also on manga reprints `_rN`), or the
   * card's own rarity for a plain parallel. See
   * `printingLabel`. Absent in older catalogs.
   */
  variantRarities?: Record<string, string>;
  /**
   * Product each reprint was reprinted in (`OP01-120_r1` → "PRB-01"), to
   * name it "PRB-01 Reprint". Absent in older catalogs.
   */
  reprintSets?: Record<string, string>;
  products: string[];
  /**
   * Block number printed on the card (the highest of its printings), which decides whether it
   * is legal in Standard (see `rotation.ts`); null for block "X" and unknown. Absent in older catalogs.
   */
  block?: number | null;
}

export interface CardSet {
  code: string;
  name: string;
  cardCount: number;
}

export interface Catalog {
  sets: CardSet[];
  cards: Card[];
}

/**
 * Physical condition of an owned copy. Same values as `CardCondition` on
 * iOS/Android. The site no longer asks for it (new copies are Near Mint); it
 * stays in the data so backups keep working with the Android app.
 */
export const CONDITIONS = [
  'Near Mint',
  'Lightly Played',
  'Moderately Played',
  'Heavily Played',
  'Damaged',
] as const;
export type Condition = (typeof CONDITIONS)[number];

/**
 * Copies of one card in one printing (standard vs. alternate art). Entries
 * saved in different conditions are added together when shown.
 */
export interface OwnedCard {
  /** Base card ID (`OP01-001`), whatever the printing. */
  cardId: string;
  condition: Condition;
  /**
   * Printing ID of an alternate art or reprint (`OP01-001_p1`). Absent for
   * the standard art, and in collections saved before printings were tracked.
   */
  printing?: string;
  quantity: number;
  dateAdded: string;
  /**
   * Set for a graded copy (a slab): its company, grade and certification
   * number (lib/grading.ts). A graded copy is its own entry and never merges
   * with raw copies. Absent for raw cards and in older saves.
   */
  grading?: Grading;
}

/** Competitive decks (stored as 'tournament') follow the ban list; casual (for fun) decks only warn about it. */
export type DeckFormat = 'tournament' | 'casual';

export interface Deck {
  id: string;
  name: string;
  leaderId: string | null;
  /** Card ID -> copies in the 50-card main deck. */
  cards: Record<string, number>;
  /**
   * Alternate art chosen per card: base card ID (Leader or main deck) ->
   * printing ID (`OP01-001_p1`). Cards not listed use the standard art.
   * Optional: decks saved before alternate arts existed don't have it.
   */
  art?: Record<string, string>;
  /**
   * Copies played in an art other than the card's main art (`art`, else the
   * standard art): printing ID (`OP17-040_p2`, or the standard art's card
   * ID) -> copies. The main art takes the rest; see `artSplit`. Optional:
   * absent when every copy of every card uses one art.
   */
  artCopies?: Record<string, number>;
  /**
   * Which Decks tab the deck is in: 'casual' decks may break the ban list (with
   * a warning), tournament decks may not. Optional: absent means 'tournament'
   * (decks saved before formats existed). See `deckFormat` in banList.ts.
   */
  format?: DeckFormat;
  createdAt: string;
  updatedAt: string;
}

export interface CardPlayRate {
  rate: number;
  avgCopies: number;
  tournamentRate: number | null;
  simRate: number | null;
  /** Rate among decklists posted on X (absent when the Leader has none). */
  xRate?: number | null;
}

export interface LeaderPlayRates {
  /** Full decklists (the only data card play rates come from). */
  decks: number;
  tournamentDecks: number;
  simDecks: number;
  /** Full decklists posted on X. */
  xDecks?: number;
  /**
   * Every appearance, including events that publish only the Leader (most
   * ChinoizeCups). Optional: older datasets don't have them.
   */
  entries?: number;
  tournamentEntries?: number;
  simEntries?: number;
  xEntries?: number;
  wins?: number;
  losses?: number;
  ties?: number;
  cards: Record<string, CardPlayRate>;
}

/** One Leader's games against one opponent. */
export interface MatchupRecord {
  games: number;
  wins: number;
  /** Turn-order split; absent unless a source records who went first. */
  firstGames?: number;
  firstWins?: number;
  secondGames?: number;
  secondWins?: number;
}

export interface PlayRateDataset {
  generatedAt: string;
  /** The set the data covers (e.g. "OP18"); absent in older datasets. */
  set?: string;
  windowDays: number;
  from: string;
  to: string;
  sources: Record<string, { events: number; decks: number; leaderOnlyEvents?: number; entries?: number }>;
  leaders: Record<string, LeaderPlayRates>;
  /** Leader -> opponent -> that Leader's games against it. */
  matchups?: Record<string, Record<string, MatchupRecord>>;
}

export const EMPTY_PLAY_RATES: PlayRateDataset = {
  generatedAt: '',
  windowDays: 0,
  from: '',
  to: '',
  sources: {},
  leaders: {},
};
