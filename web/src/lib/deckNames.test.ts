// Same cases as OnePieceTCG/OnePieceTCGTests/DeckNamesTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/DeckNamesTest.kt.
import { describe, expect, it } from 'vitest';
import { cleanDeckName, deckNameError, isDeckNameTaken, uniqueDeckName } from './deckNames';

const decks = [
  { id: '1', name: 'Red Zoro' },
  { id: '2', name: 'Red Zoro (2)' },
  { id: '3', name: 'Blue  Doffy ' },
];

describe('deck names', () => {
  it('cleans spaces', () => {
    expect(cleanDeckName('  Red   Zoro ')).toBe('Red Zoro');
  });

  it('compares without case and extra spaces', () => {
    expect(isDeckNameTaken(decks, 'red zoro')).toBe(true);
    expect(isDeckNameTaken(decks, 'Blue Doffy')).toBe(true);
    expect(isDeckNameTaken(decks, 'Green Uta')).toBe(false);
  });

  it('ignores the deck being renamed', () => {
    expect(isDeckNameTaken(decks, 'Red Zoro', '1')).toBe(false);
    expect(isDeckNameTaken(decks, 'Red Zoro', '3')).toBe(true);
  });

  it('numbers a taken name', () => {
    expect(uniqueDeckName(decks, 'Red Zoro')).toBe('Red Zoro (3)');
    expect(uniqueDeckName(decks, 'Blue Doffy')).toBe('Blue Doffy (2)');
    expect(uniqueDeckName(decks, ' Green  Uta ')).toBe('Green Uta');
    expect(uniqueDeckName([], '   ')).toBe('Deck');
  });

  it('explains why a name is refused', () => {
    expect(deckNameError(decks, '  ')).toBe('Give the deck a name.');
    expect(deckNameError(decks, 'RED ZORO')).toBe('You already have a deck called “RED ZORO”. Pick another name.');
    expect(deckNameError(decks, 'Red Zoro', '1')).toBeNull();
    expect(deckNameError(decks, 'Green Uta')).toBeNull();
  });
});
