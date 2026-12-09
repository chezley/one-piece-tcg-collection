// Official One Piece Card Game construction rules. Port of
// OnePieceTCG/DeckBuilding/DeckRules.swift — keep the two in step.
//  - exactly 1 Leader, plus a main deck of exactly 50 cards;
//  - the main deck holds Characters, Events and Stages only;
//  - every main-deck card shares at least one color with the Leader;
//  - at most 4 copies of any card number, except cards whose text says "you may
//    have any number of this card in your deck" (Pacifista, Biscuit Warrior…);
//  - deckbuilding rules printed on the Leader ("Under the rules of this game, you
//    can only include {East Blue} type cards in your deck", see `leaderRules`).
import { MAIN_DECK_CATEGORIES } from './types';

export const MAIN_DECK_SIZE = 50;
export const MAX_COPIES = 4;

export interface DeckCard {
  id: string;
  category: string | null;
  colors: string[];
  /** Card text; read for "any number of this card" (see `copyLimit`) and a Leader's deckbuilding rules (`leaderRules`). */
  effect?: string | null;
  /** Read for a Leader's cost rules ("you cannot include cards with a cost of 5 or more"). */
  cost?: number | null;
  /** Types ("East Blue", "Straw Hat Crew"); read for a Leader's type rules. */
  traits?: string[];
}

/**
 * A deckbuilding rule printed on a Leader:
 * - `cost`: no `category` cards (any card when null) with a cost of `cost` or more (`orMore`) or less;
 * - `onlyType`: only cards of this type ({East Blue}).
 */
export type LeaderRule =
  | { kind: 'cost'; category: string | null; cost: number; orMore: boolean }
  | { kind: 'onlyType'; type: string };

const CATEGORY_WORDS: Record<string, string | null> = { cards: null, characters: 'Character', events: 'Event', stages: 'Stage' };

/**
 * The deckbuilding rules in a Leader's text ("Under the rules of this game, you cannot include
 * Events with a cost of 2 or more in your deck"), e.g. P-117 Nami, OP12-001 Silvers Rayleigh and
 * OP13-079 Imu. Read from the text, so new Leaders with the same wording are covered too.
 */
export function leaderRules(leader: DeckCard): LeaderRule[] {
  const text = leader.effect ?? '';
  const rules: LeaderRule[] = [];
  for (const m of text.matchAll(/cannot include (cards|characters|events|stages) with a cost of (\d+) or (more|less)/gi)) {
    rules.push({ kind: 'cost', category: CATEGORY_WORDS[m[1].toLowerCase()], cost: Number(m[2]), orMore: m[3].toLowerCase() === 'more' });
  }
  for (const m of text.matchAll(/can only include \{([^}]+)\} type cards/gi)) rules.push({ kind: 'onlyType', type: m[1] });
  return rules;
}

/** "cards with a cost of 5 or more", "only {East Blue} type cards". */
export function describeLeaderRule(rule: LeaderRule): string {
  if (rule.kind === 'onlyType') return `only {${rule.type}} type cards`;
  const what = rule.category ? `${rule.category}s` : 'cards';
  return `no ${what} with a cost of ${rule.cost} or ${rule.orMore ? 'more' : 'less'}`;
}

/** The first rule of the Leader's that `card` breaks, or null. */
export function brokenLeaderRule(card: DeckCard, leader: DeckCard): LeaderRule | null {
  for (const rule of leaderRules(leader)) {
    if (rule.kind === 'onlyType') {
      if (!(card.traits ?? []).includes(rule.type)) return rule;
    } else if ((rule.category === null || card.category === rule.category) && card.cost != null) {
      if (rule.orMore ? card.cost >= rule.cost : card.cost <= rule.cost) return rule;
    }
  }
  return null;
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
  | { kind: 'leaderRule'; id: string; rule: LeaderRule }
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
    case 'leaderRule':
      return `${v.id} isn't allowed by your Leader: ${describeLeaderRule(v.rule)}.`;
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
  const rule = brokenLeaderRule(card, leader);
  if (rule) return { kind: 'leaderRule', id: card.id, rule };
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
