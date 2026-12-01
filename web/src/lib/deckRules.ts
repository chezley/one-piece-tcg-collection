// Official One Piece Card Game construction rules. Port of
// OnePieceTCG/DeckBuilding/DeckRules.swift — keep the two in step.
//  - exactly 1 Leader, plus a main deck of exactly 50 cards;
//  - the main deck holds Characters, Events and Stages only;
//  - every main-deck card shares at least one color with the Leader;
//  - at most 4 copies of any card number, except cards whose text says "you may
//    have any number of this card in your deck" (Pacifista, Biscuit Warrior…).
import { MAIN_DECK_CATEGORIES } from './types';

export const MAIN_DECK_SIZE = 50;
export const MAX_COPIES = 4;

export interface DeckCard {
  id: string;
  category: string | null;
  colors: string[];
  /** Card text; only read for "any number of this card" (see `copyLimit`). */
  effect?: string | null;
}

/** Whether the card's text lifts the 4-copy limit ("you may have any number of this card in your deck"). */
export function allowsAnyNumber(card: DeckCard): boolean {
  return /any number of this card in your deck/i.test(card.effect ?? '');
}

/** Most copies of `card` a deck may run: 4, or the whole main deck for "any number" cards. */
export function copyLimit(card: DeckCard): number {
  return allowsAnyNumber(card) ? MAIN_DECK_SIZE : MAX_COPIES;
}

export type DeckRuleViolation =
  | { kind: 'noLeader' }
  | { kind: 'notALeader'; id: string }
  | { kind: 'leaderInMainDeck'; id: string }
  | { kind: 'notAMainDeckCard'; id: string }
  | { kind: 'colorMismatch'; id: string }
  | { kind: 'tooManyCopies'; id: string; max: number }
  | { kind: 'deckFull' }
  | { kind: 'wrongDeckSize'; count: number };

export function describeViolation(v: DeckRuleViolation): string {
  switch (v.kind) {
    case 'noLeader':
      return 'Choose a Leader first.';
    case 'notALeader':
      return `${v.id} is not a Leader card.`;
    case 'leaderInMainDeck':
      return `${v.id} is a Leader and can't go in the main deck.`;
    case 'notAMainDeckCard':
      return `${v.id} can't be put in a deck.`;
    case 'colorMismatch':
      return `${v.id} doesn't share a color with your Leader.`;
    case 'tooManyCopies':
      return `You can run at most ${v.max} copies of ${v.id}.`;
    case 'deckFull':
      return `Your deck already has ${MAIN_DECK_SIZE} cards.`;
    case 'wrongDeckSize':
      return `A deck needs exactly ${MAIN_DECK_SIZE} cards (plus the Leader); it has ${v.count}.`;
  }
}

export function eligibilityViolation(card: DeckCard, leader: DeckCard): DeckRuleViolation | null {
  if (card.category === 'Leader') return { kind: 'leaderInMainDeck', id: card.id };
  if (!card.category || !(MAIN_DECK_CATEGORIES as string[]).includes(card.category)) {
    return { kind: 'notAMainDeckCard', id: card.id };
  }
  if (!card.colors.some((c) => leader.colors.includes(c))) return { kind: 'colorMismatch', id: card.id };
  return null;
}

export function isEligible(card: DeckCard, leader: DeckCard): boolean {
  return eligibilityViolation(card, leader) === null;
}

export function totalCards(counts: Record<string, number>): number {
  return Object.values(counts).reduce((sum, n) => sum + n, 0);
}

/** Why one more copy of `card` can't be added, or null if it can. */
export function additionViolation(
  card: DeckCard,
  counts: Record<string, number>,
  leader: DeckCard | null,
): DeckRuleViolation | null {
  if (!leader) return { kind: 'noLeader' };
  const eligibility = eligibilityViolation(card, leader);
  if (eligibility) return eligibility;
  if ((counts[card.id] ?? 0) >= copyLimit(card)) return { kind: 'tooManyCopies', id: card.id, max: copyLimit(card) };
  if (totalCards(counts) >= MAIN_DECK_SIZE) return { kind: 'deckFull' };
  return null;
}

/** How many copies a bulk "+4" adds at once. */
export const BULK_COPIES = MAX_COPIES;

/**
 * How many of `wanted` copies of `card` can be added right now: as many as
 * fit under the copy limit and the 50-card cap, or 0 when even one can't
 * (then `additionViolation` says why).
 */
export function addableCopies(
  card: DeckCard,
  counts: Record<string, number>,
  leader: DeckCard | null,
  wanted: number = BULK_COPIES,
): number {
  if (wanted <= 0 || additionViolation(card, counts, leader)) return 0;
  return Math.min(wanted, copyLimit(card) - (counts[card.id] ?? 0), MAIN_DECK_SIZE - totalCards(counts));
}

/** Every rule a finished deck breaks; empty means tournament-legal (ban list aside). */
export function validateDeck(
  leader: DeckCard | null,
  cards: Array<{ card: DeckCard; count: number }>,
): DeckRuleViolation[] {
  if (!leader) return [{ kind: 'noLeader' }];
  const violations: DeckRuleViolation[] = [];
  if (leader.category !== 'Leader') violations.push({ kind: 'notALeader', id: leader.id });
  for (const { card, count } of [...cards].sort((a, b) => a.card.id.localeCompare(b.card.id))) {
    if (count <= 0) continue;
    const v = eligibilityViolation(card, leader);
    if (v) violations.push(v);
    if (count > copyLimit(card)) violations.push({ kind: 'tooManyCopies', id: card.id, max: copyLimit(card) });
  }
  const total = cards.reduce((sum, c) => sum + c.count, 0);
  if (total !== MAIN_DECK_SIZE) violations.push({ kind: 'wrongDeckSize', count: total });
  return violations;
}
