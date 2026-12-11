// Matchup prep: for the Leaders a deck is most likely to face, its record
// against each, their key cards (most played in that Leader's lists) and
// which cards in the deck can deal with them. "Answers" come from simple
// rules over the card text (K.O. / return to hand / bottom of deck / trash /
// rest effects against the threat's cost and power, Blockers against Rush),
// so they are a hint, not a verdict.
// Shared logic: OnePieceTCG/OnePieceTCG/DeckBuilding/MatchupPrep.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/MatchupPrep.kt;
// tests mirror matchupPrep.test.ts (MatchupPrepTests.swift, MatchupPrepTest.kt).
import { matchupRows, MIN_PLAY_SHARE, type MatchupRow } from './matchups';
import type { PlayRateDataset } from './types';

/** How many opposing Leaders the prep covers. */
export const PREP_OPPONENTS = 8;
/** Key cards shown per opposing Leader. */
export const KEY_CARDS = 8;
/** A card is "key" only if at least this share of the Leader's lists run it. */
export const KEY_CARD_MIN_RATE = 0.5;

export type AnswerKind = 'ko' | 'bottom' | 'bounce' | 'trash' | 'rest' | 'blocker';

/** Strongest first: the order answers are listed in and the one a card is shown with. */
export const ANSWER_KINDS: AnswerKind[] = ['ko', 'bottom', 'bounce', 'trash', 'rest', 'blocker'];

export const ANSWER_LABELS: Record<AnswerKind, string> = {
  ko: 'K.O.',
  bottom: 'Bottom of deck',
  bounce: 'Return to hand',
  trash: 'Trash',
  rest: 'Rest',
  blocker: 'Blocker vs Rush',
};

/** The card fields matchup prep reads. */
export interface PrepCard {
  id: string;
  /** "Character", "Event", "Stage" or "Leader". */
  category: string;
  cost: number | null;
  power: number | null;
  effect: string | null;
  trigger: string | null;
}

/** One removal effect found in a card's text. */
export interface Removal {
  kind: Exclude<AnswerKind, 'blocker'>;
  characters: boolean;
  stages: boolean;
  /** Only hits targets with this cost or less (null: no cost limit). */
  maxCost: number | null;
  /** Only hits targets with exactly this cost. */
  exactCost: number | null;
  /** Only hits targets with this power or less. */
  maxPower: number | null;
  /** Only hits rested targets. */
  restedOnly: boolean;
}

export interface Answer {
  cardId: string;
  kind: AnswerKind;
  restedOnly: boolean;
}

export interface Threat {
  cardId: string;
  /** Share (0...1) of the opposing Leader's lists that run it. */
  rate: number;
  /** Average copies in the lists that run it. */
  avgCopies: number;
  /** Characters and Stages can be answered; Events can't. */
  answerable: boolean;
  answers: Answer[];
}

export interface PrepRow {
  opponent: string;
  /** Share (0...1) of all Leader appearances. */
  playShare: number;
  /** Decklists the key cards come from. */
  lists: number;
  /** Your Leader's record against it. */
  record: MatchupRow;
  threats: Threat[];
}

const CLAUSE = /(K\.O\.|Return|Place|Rest|Trash) (?:up to (?:a total of )?\d+|all) (of your opponent's )?(rested )?(Characters?|cards?|Stages?)\b/gi;

function limit(rest: string): Pick<Removal, 'maxCost' | 'exactCost' | 'maxPower'> | null {
  const none = { maxCost: null, exactCost: null, maxPower: null };
  if (!/^ (with|that|other than|except)\b/.test(rest)) return none;
  const cost = /^ with (?:a )?(?:base )?cost of (\d+)( or less| or more)?/.exec(rest);
  if (cost) {
    if (cost[2] === ' or more') return null;
    const n = Number(cost[1]);
    return cost[2] ? { ...none, maxCost: n } : { ...none, exactCost: n };
  }
  const power = /^ with (?:a )?(?:base )?power of (\d+) or less/.exec(rest) ?? /^ with (\d+) (?:base )?power or less/.exec(rest);
  if (power) return { ...none, maxPower: Number(power[1]) };
  // Any other condition ("with a total cost of…", "that…"): don't guess.
  return null;
}

/** Removal effects in a card's text that hit the opponent's Characters or Stages. */
export function removals(text: string | null | undefined): Removal[] {
  if (!text) return [];
  const t = text.replace(/’/g, "'");
  const found: Removal[] = [];
  for (const m of t.matchAll(CLAUSE)) {
    const verb = m[1].toLowerCase();
    const opponents = !!m[2];
    const target = m[4].toLowerCase();
    const rest = t.slice(m.index! + m[0].length);
    const sentence = rest.split(/\n|\. /)[0];
    let kind: Removal['kind'];
    if (verb === 'k.o.') kind = 'ko';
    else if (verb === 'rest') kind = 'rest';
    else if (verb === 'trash') kind = 'trash';
    else if (verb === 'return' && /to the owner's hand/.test(sentence)) kind = 'bounce';
    else if (verb === 'place' && /bottom of (?:the|their) owner's deck/.test(sentence)) kind = 'bottom';
    else continue;
    // "Place up to 1 Character … at the bottom of the owner's deck" hits either side; others must name the opponent.
    if (!opponents && kind !== 'bottom') continue;
    if (target.startsWith('card') && !opponents) continue;
    const lim = limit(rest);
    if (!lim) continue;
    found.push({
      kind,
      characters: !target.startsWith('stage'),
      stages: !target.startsWith('character'),
      ...lim,
      restedOnly: !!m[3],
    });
  }
  return found;
}

export function hasBlocker(card: PrepCard): boolean {
  return /(^|\n)\[Blocker\]|this Character gains \[Blocker\]/.test(card.effect ?? '');
}

export function hasRush(card: PrepCard): boolean {
  return /(^|\n)\[Rush\]|this Character gains \[Rush\]/.test(card.effect ?? '');
}

/** Whether a removal effect can hit `threat` (by category, cost and power). */
export function canHit(removal: Removal, threat: PrepCard): boolean {
  if (threat.category === 'Character' ? !removal.characters : threat.category === 'Stage' ? !removal.stages : true) return false;
  if (removal.maxCost !== null && (threat.cost === null || threat.cost > removal.maxCost)) return false;
  if (removal.exactCost !== null && threat.cost !== removal.exactCost) return false;
  if (removal.maxPower !== null && (threat.power === null || threat.power > removal.maxPower)) return false;
  return true;
}

/**
 * Your cards that can deal with `threat`, strongest kind first (then in the
 * order given). Each card is listed once, with its best answer; effects that
 * only hit rested targets rank after the rest.
 */
export function answersFor(threat: PrepCard, yours: PrepCard[]): Answer[] {
  const rank = (a: Answer) => ANSWER_KINDS.indexOf(a.kind) + (a.restedOnly ? ANSWER_KINDS.length : 0);
  const out: { answer: Answer; order: number }[] = [];
  yours.forEach((card, order) => {
    const hits = [...removals(card.effect), ...removals(card.trigger)]
      .filter((r) => canHit(r, threat))
      .map((r): Answer => ({ cardId: card.id, kind: r.kind, restedOnly: r.restedOnly }));
    if (threat.category === 'Character' && hasRush(threat) && hasBlocker(card)) {
      hits.push({ cardId: card.id, kind: 'blocker', restedOnly: false });
    }
    if (!hits.length) return;
    const best = hits.reduce((a, b) => (rank(b) < rank(a) ? b : a));
    out.push({ answer: best, order });
  });
  return out.sort((a, b) => rank(a.answer) - rank(b.answer) || a.order - b.order).map((x) => x.answer);
}

/**
 * The Leaders you are most likely to face: most played first (all
 * appearances; ties by card ID), at least MIN_PLAY_SHARE of play, your own
 * Leader left out.
 */
export function prepOpponents(ds: PlayRateDataset, leaderId: string, count: number = PREP_OPPONENTS): { id: string; playShare: number }[] {
  const all = Object.entries(ds.leaders);
  const total = all.reduce((sum, [, s]) => sum + (s.entries ?? s.decks), 0);
  if (!total) return [];
  return all
    .map(([id, s]) => ({ id, entries: s.entries ?? s.decks, playShare: (s.entries ?? s.decks) / total }))
    .filter((l) => l.id !== leaderId && l.playShare >= MIN_PLAY_SHARE)
    .sort((a, b) => b.entries - a.entries || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0))
    .slice(0, count)
    .map(({ id, playShare }) => ({ id, playShare }));
}

/** The cards most played with `leaderId`: highest play rate, then average copies, then card ID. */
export function keyCards(
  ds: PlayRateDataset,
  leaderId: string,
  count: number = KEY_CARDS,
  minRate: number = KEY_CARD_MIN_RATE,
): { cardId: string; rate: number; avgCopies: number }[] {
  const cards = ds.leaders[leaderId]?.cards ?? {};
  return Object.entries(cards)
    .filter(([, r]) => r.rate >= minRate)
    .sort(([a, l], [b, r]) => r.rate - l.rate || r.avgCopies - l.avgCopies || (a < b ? -1 : a > b ? 1 : 0))
    .slice(0, count)
    .map(([cardId, r]) => ({ cardId, rate: r.rate, avgCopies: r.avgCopies }));
}

/**
 * Matchup prep for a deck: `yourCardIds` are the Leader and main-deck cards
 * (cards missing from `lookup` are skipped, as are threats missing from it).
 */
export function matchupPrep(
  ds: PlayRateDataset,
  leaderId: string,
  yourCardIds: string[],
  lookup: (id: string) => PrepCard | undefined,
  count: number = PREP_OPPONENTS,
): PrepRow[] {
  const yours = yourCardIds.map(lookup).filter((c): c is PrepCard => !!c);
  const opponents = prepOpponents(ds, leaderId, count);
  const records = matchupRows(ds, leaderId, opponents.map((o) => o.id));
  return opponents.map((o, i) => ({
    opponent: o.id,
    playShare: o.playShare,
    lists: ds.leaders[o.id]?.decks ?? 0,
    record: records[i],
    threats: keyCards(ds, o.id).flatMap((k) => {
      const card = lookup(k.cardId);
      if (!card) return [];
      const answerable = card.category === 'Character' || card.category === 'Stage';
      return [{ ...k, answerable, answers: answerable ? answersFor(card, yours) : [] }];
    }),
  }));
}
