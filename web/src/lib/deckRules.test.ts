import { describe, expect, it } from 'vitest';
import { addableCopies, additionViolation, copyLimit, describeViolation, MAIN_DECK_SIZE, validateDeck, type DeckCard } from './deckRules';

const leader: DeckCard = { id: 'OP01-001', category: 'Leader', colors: ['Red', 'Green'] };
const red: DeckCard = { id: 'OP01-004', category: 'Character', colors: ['Red'] };
const blue: DeckCard = { id: 'OP01-060', category: 'Character', colors: ['Blue'] };
const event: DeckCard = { id: 'OP01-026', category: 'Event', colors: ['Green'] };

describe('additionViolation', () => {
  it('requires a leader', () => {
    expect(additionViolation(red, {}, null)).toEqual({ kind: 'noLeader' });
  });
  it('allows matching colors', () => {
    expect(additionViolation(red, {}, leader)).toBeNull();
    expect(additionViolation(event, {}, leader)).toBeNull();
  });
  it('rejects off-color cards and leaders', () => {
    expect(additionViolation(blue, {}, leader)?.kind).toBe('colorMismatch');
    expect(additionViolation({ ...leader, id: 'OP01-002' }, {}, leader)?.kind).toBe('leaderInMainDeck');
  });
  it('caps copies at 4', () => {
    expect(additionViolation(red, { [red.id]: 4 }, leader)?.kind).toBe('tooManyCopies');
  });
  it('caps the deck at 50', () => {
    expect(additionViolation(red, { other: MAIN_DECK_SIZE }, leader)).toEqual({ kind: 'deckFull' });
  });
});

describe('addableCopies', () => {
  it('adds 4 copies of a new card', () => {
    expect(addableCopies(red, {}, leader)).toBe(4);
  });
  it('tops up to the copy limit', () => {
    expect(addableCopies(red, { [red.id]: 1 }, leader)).toBe(3);
    expect(addableCopies(red, { [red.id]: 4 }, leader)).toBe(0);
  });
  it('stops at 50 cards', () => {
    expect(addableCopies(red, { other: MAIN_DECK_SIZE - 2 }, leader)).toBe(2);
    expect(addableCopies(red, { other: MAIN_DECK_SIZE }, leader)).toBe(0);
  });
  it('adds nothing that breaks a rule', () => {
    expect(addableCopies(blue, {}, leader)).toBe(0);
    expect(addableCopies(red, {}, null)).toBe(0);
  });
  it('honours a smaller request', () => {
    expect(addableCopies(red, {}, leader, 1)).toBe(1);
    expect(addableCopies(red, {}, leader, 0)).toBe(0);
  });
});

describe('validateDeck', () => {
  it('flags wrong size and lists issues in card order', () => {
    const issues = validateDeck(leader, [
      { card: blue, count: 1 },
      { card: red, count: 5 },
    ]);
    expect(issues.map((v) => v.kind)).toEqual(['tooManyCopies', 'colorMismatch', 'wrongDeckSize']);
    expect(describeViolation(issues[2])).toContain('it has 6');
  });
  it('accepts a legal deck', () => {
    const cards = Array.from({ length: 13 }, (_, i) => ({
      card: { id: `X-${i}`, category: 'Character', colors: ['Red'] },
      count: i < 12 ? 4 : 2,
    }));
    expect(validateDeck(leader, cards)).toEqual([]);
  });
});

// Same cases as DeckRulesTests.testAnyNumberCards* in OnePieceTCGTests/DeckRulesTests.swift.
describe('"any number of this card" cards', () => {
  const pacifista: DeckCard = {
    id: 'OP01-075',
    category: 'Character',
    colors: ['Red'],
    effect: 'Under the rules of this game, you may have any number of this card in your deck. [Blocker]',
  };
  it('lift the 4-copy limit up to the deck size', () => {
    expect(copyLimit(red)).toBe(4);
    expect(copyLimit(pacifista)).toBe(MAIN_DECK_SIZE);
    expect(additionViolation(pacifista, { 'OP01-075': 9 }, leader)).toBeNull();
    expect(addableCopies(pacifista, { 'OP01-075': 4 }, leader)).toBe(4);
  });
  it('are legal with more than 4 copies', () => {
    const cards = [
      { card: pacifista, count: 10 },
      ...Array.from({ length: 10 }, (_, i) => ({ card: { id: `X-${i}`, category: 'Character', colors: ['Red'] }, count: 4 })),
    ];
    expect(validateDeck(leader, cards)).toEqual([]);
  });
});
