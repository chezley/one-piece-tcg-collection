import { readdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  addableCopies,
  additionViolation,
  copyLimit,
  describeViolation,
  eligibilityViolation,
  leaderRules,
  MAIN_DECK_SIZE,
  validateDeck,
  type DeckCard,
} from './deckRules';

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

// Same cases as DeckRulesTests.testLeaderRules* in OnePieceTCGTests/DeckRulesTests.swift.
describe('Leader deckbuilding rules', () => {
  const nami: DeckCard = {
    id: 'P-117',
    category: 'Leader',
    colors: ['Blue'],
    effect:
      'Under the rules of this game, you can only include {East Blue} type cards in your deck and when your deck is reduced to 0, you win the game instead of losing.',
  };
  const rayleigh: DeckCard = {
    id: 'OP12-001',
    category: 'Leader',
    colors: ['Red'],
    effect: 'Under the rules of this game, you cannot include cards with a cost of 5 or more in your deck.',
  };
  const imu: DeckCard = {
    id: 'OP13-079',
    category: 'Leader',
    colors: ['Black'],
    effect:
      'Under the rules of this game, you cannot include Events with a cost of 2 or more in your deck and at the start of the game, play up to 1 {Mary Geoise} type Stage card from your deck.',
  };
  const card = (id: string, category: string, colors: string[], cost: number | null, traits: string[] = []): DeckCard => ({ id, category, colors, cost, traits });

  it('reads the rules from the Leader text', () => {
    expect(leaderRules(nami)).toEqual([{ kind: 'onlyType', type: 'East Blue' }]);
    expect(leaderRules(rayleigh)).toEqual([{ kind: 'cost', category: null, cost: 5, orMore: true }]);
    expect(leaderRules(imu)).toEqual([{ kind: 'cost', category: 'Event', cost: 2, orMore: true }]);
    expect(leaderRules(leader)).toEqual([]);
  });

  it('only {East Blue} cards for P-117 Nami', () => {
    expect(eligibilityViolation(card('A', 'Character', ['Blue'], 3, ['East Blue', 'Straw Hat Crew']), nami)).toBeNull();
    const v = eligibilityViolation(card('B', 'Character', ['Blue'], 3, ['Navy']), nami);
    expect(v?.kind).toBe('leaderRule');
    expect(describeViolation(v!)).toBe("B isn't allowed by your Leader: only {East Blue} type cards.");
    expect(eligibilityViolation(card('C', 'Event', ['Blue'], 1), nami)?.kind).toBe('leaderRule');
  });

  it('no cards with a cost of 5 or more for OP12-001 Silvers Rayleigh', () => {
    expect(eligibilityViolation(card('A', 'Character', ['Red'], 4), rayleigh)).toBeNull();
    const v = eligibilityViolation(card('B', 'Event', ['Red'], 5), rayleigh);
    expect(describeViolation(v!)).toBe("B isn't allowed by your Leader: no cards with a cost of 5 or more.");
    expect(eligibilityViolation(card('C', 'Character', ['Red'], 7), rayleigh)?.kind).toBe('leaderRule');
  });

  it('no Events with a cost of 2 or more for OP13-079 Imu', () => {
    expect(eligibilityViolation(card('A', 'Event', ['Black'], 1), imu)).toBeNull();
    expect(eligibilityViolation(card('B', 'Character', ['Black'], 9), imu)).toBeNull();
    const v = eligibilityViolation(card('C', 'Event', ['Black'], 2), imu);
    expect(describeViolation(v!)).toBe("C isn't allowed by your Leader: no Events with a cost of 2 or more.");
  });

  it('checks colors before the Leader rule, and applies to additions and whole decks', () => {
    expect(eligibilityViolation(card('A', 'Character', ['Red'], 1, ['Navy']), nami)?.kind).toBe('colorMismatch');
    expect(additionViolation(card('B', 'Character', ['Red'], 6), {}, rayleigh)?.kind).toBe('leaderRule');
    expect(validateDeck(rayleigh, [{ card: card('B', 'Character', ['Red'], 6), count: 1 }]).map((v) => v.kind)).toEqual(['leaderRule', 'wrongDeckSize']);
  });

  it('understands every Leader in the card list that restricts deckbuilding', () => {
    const dir = fileURLToPath(new URL('../../../OnePieceTCG/OnePieceTCG/CatalogData/', import.meta.url));
    const leaders = readdirSync(dir)
      .filter((f) => f.endsWith('.json'))
      .flatMap((f) => (JSON.parse(readFileSync(dir + f, 'utf8')) as { cards: Array<{ id: string; category?: string; type?: string; effect?: string | null }> }).cards)
      .filter((c) => (c.category ?? c.type) === 'Leader');
    // Any Leader text about what a deck may include must be read as a rule; new wording fails here.
    const restricting = leaders.filter((c) => /\binclude\b[^.]*\bin your deck/i.test(c.effect ?? ''));
    const unread = restricting.filter((c) => leaderRules({ id: c.id, category: 'Leader', colors: [], effect: c.effect }).length === 0);
    expect(unread.map((c) => c.id)).toEqual([]);
    expect(restricting.map((c) => c.id)).toEqual(expect.arrayContaining(['P-117', 'OP12-001', 'OP13-079']));
  });
});
