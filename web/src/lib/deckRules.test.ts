import { describe, expect, it } from 'vitest';
import { additionViolation, describeViolation, MAIN_DECK_SIZE, validateDeck, type DeckCard } from './deckRules';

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
