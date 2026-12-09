// The official ban list: cards no deck may include, and pairs of cards that can't be
// in the same deck. Port: OnePieceTCG/OnePieceTCG/DeckBuilding/BanList.swift. Change them
// together: banList.test.ts checks that every card number here also appears in the Swift file.
//
// Source: https://en.onepiece-cardgame.com/rules/restriction/ (Bandai). Bans cover every
// printing of a card (alternate arts included); decks store the base card number, so a
// plain number check is enough. When Bandai updates the list, update BANNED_CARDS,
// BANNED_PAIRS and BAN_LIST_EFFECTIVE here and in the Swift file.
//
// Decks come in two formats (the two tabs of the Decks page): Competitive decks refuse
// anything the ban list forbids, Casual decks accept it and show a warning.

import type { DeckFormat } from './types';

/** When the current list took effect (YYYY-MM-DD). */
export const BAN_LIST_EFFECTIVE = '2026-11-27';

/** Where players can read the official list. */
export const BAN_LIST_URL = 'https://en.onepiece-cardgame.com/rules/restriction/';

/** Cards that can't be included in any deck, by card number. */
export const BANNED_CARDS: Record<string, string> = {
  'OP03-040': 'Nami',
  'OP06-047': 'Charlotte Pudding',
  'OP06-086': 'Gecko Moria',
  'OP06-116': 'Reject',
  'OP14-020': 'Dracule Mihawk',
  'ST10-001': 'Trafalgar Law',
};

/** Pairs of cards that can't be included in the same deck (either may be the Leader). */
export const BANNED_PAIRS: Array<[string, string]> = [
  ['EB04-058', 'OP07-115'],
  ['OP11-040', 'OP11-067'],
  ['OP11-040', 'OP08-069'],
  ['EB05-001', 'OP13-001'],
  ['EB05-001', 'OP01-002'],
];

/** The Decks page tabs, in order, and what each is called. */
export const DECK_FORMATS: DeckFormat[] = ['tournament', 'casual'];
export const DECK_FORMAT_NAMES: Record<DeckFormat, string> = { tournament: 'Competitive', casual: 'Casual' };

/** A deck's format; decks saved before formats existed are tournament decks. */
export function deckFormat(deck: { format?: DeckFormat | null }): DeckFormat {
  return deck.format === 'casual' ? 'casual' : 'tournament';
}

export type BanViolation = { kind: 'banned'; id: string } | { kind: 'bannedPair'; a: string; b: string };

export function isBanned(id: string): boolean {
  return id in BANNED_CARDS;
}

/** `names` maps card numbers to names for the message; falls back to the bare number. */
export function describeBan(v: BanViolation, names: (id: string) => string | undefined = () => undefined): string {
  const label = (id: string) => {
    const name = names(id) ?? BANNED_CARDS[id];
    return name ? `${name} (${id})` : id;
  };
  switch (v.kind) {
    case 'banned':
      return `${label(v.id)} is banned and can't be played in official events.`;
    case 'bannedPair':
      return `${label(v.a)} and ${label(v.b)} are banned together and can't be in the same deck.`;
  }
}

/**
 * Every ban the deck breaks: banned cards first (Leader, then cards by number), then banned
 * pairs in list order. `cardIds` are the main deck's card numbers (copies don't matter).
 */
export function banViolations(leaderId: string | null, cardIds: string[]): BanViolation[] {
  const inDeck = new Set(cardIds);
  if (leaderId) inDeck.add(leaderId);
  const banned = [...inDeck]
    .filter(isBanned)
    .sort((a, b) => (a === leaderId ? -1 : b === leaderId ? 1 : a.localeCompare(b)))
    .map((id): BanViolation => ({ kind: 'banned', id }));
  const pairs = BANNED_PAIRS.filter(([a, b]) => inDeck.has(a) && inDeck.has(b)).map(([a, b]): BanViolation => ({ kind: 'bannedPair', a, b }));
  return [...banned, ...pairs];
}

/**
 * The bans that adding `cardId` to the deck (or making it the Leader) would newly break:
 * what to warn about as it is added. Empty when it breaks none, or only ones already broken.
 */
export function bansAddedBy(cardId: string, leaderId: string | null, cardIds: string[]): BanViolation[] {
  const inDeck = new Set(cardIds);
  if (leaderId) inDeck.add(leaderId);
  if (inDeck.has(cardId)) return [];
  const result: BanViolation[] = [];
  if (isBanned(cardId)) result.push({ kind: 'banned', id: cardId });
  for (const [a, b] of BANNED_PAIRS) {
    if ((a === cardId && inDeck.has(b)) || (b === cardId && inDeck.has(a))) result.push({ kind: 'bannedPair', a, b });
  }
  return result;
}

/**
 * Why a deck of this format refuses `cardId` as a new card or Leader: the first ban it would
 * newly break in a tournament deck. Null when it's allowed; casual decks allow everything.
 */
export function banRefusal(format: DeckFormat, cardId: string, leaderId: string | null, cardIds: string[]): BanViolation | null {
  return format === 'tournament' ? bansAddedBy(cardId, leaderId, cardIds)[0] ?? null : null;
}

/** The message for a refusal from `banRefusal`. */
export function describeRefusal(v: BanViolation, names: (id: string) => string | undefined = () => undefined): string {
  return `${describeBan(v, names)} ${DECK_FORMAT_NAMES.tournament} decks follow the ban list: make it a ${DECK_FORMAT_NAMES.casual} deck to play it anyway.`;
}

/** Why a deck can't move to `format`, or null if it can: only a deck that breaks no ban may become a tournament deck. */
export function formatChangeRefusal(format: DeckFormat, leaderId: string | null, cardIds: string[]): string | null {
  if (format !== 'tournament') return null;
  const n = banViolations(leaderId, cardIds).length;
  if (n === 0) return null;
  return `This deck breaks the ban list (${n} ${n === 1 ? 'problem' : 'problems'}). Remove the banned cards before making it a ${DECK_FORMAT_NAMES.tournament} deck.`;
}

/**
 * Why a list can't be imported as a `format` deck, or null if it can: a list
 * that breaks the ban list can only become a casual deck.
 */
export function importRefusal(format: DeckFormat, leaderId: string, cardIds: string[]): string | null {
  if (format !== 'tournament') return null;
  const n = banViolations(leaderId, cardIds).length;
  if (n === 0) return null;
  return `This list breaks the ban list (${n} ${n === 1 ? 'problem' : 'problems'}), so it can only be a ${DECK_FORMAT_NAMES.casual} deck.`;
}

/** The format an imported list goes in when none is chosen: tournament, unless it breaks the ban list. */
export function importFormat(leaderId: string, cardIds: string[]): DeckFormat {
  return banViolations(leaderId, cardIds).length ? 'casual' : 'tournament';
}
