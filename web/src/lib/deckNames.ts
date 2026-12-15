// Deck names are unique (owner request, 2026-12-15, with ticket #191): a new deck named after
// its Leader, or an imported one, gets " (2)", " (3)"… when the name is taken; renaming to a
// name another deck has is refused. Names compare without case and extra spaces.
// Ports: OnePieceTCG/OnePieceTCG/DeckBuilding/DeckNames.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/DeckNames.kt. Change them together;
// deckNames.test.ts, DeckNamesTests.swift and DeckNamesTest.kt have the same cases.
//
// Decks that already share a name (saved before this rule, or synced from two devices) keep it
// until one is renamed.

import type { Deck } from './types';

/** Spaces trimmed and runs of spaces made one. */
export function cleanDeckName(name: string): string {
  return name.replace(/\s+/g, ' ').trim();
}

const key = (name: string) => cleanDeckName(name).toLowerCase();

/** Whether another deck (not `exceptId`) already has this name. */
export function isDeckNameTaken(decks: readonly Pick<Deck, 'id' | 'name'>[], name: string, exceptId?: string | null): boolean {
  const k = key(name);
  return decks.some((d) => d.id !== exceptId && key(d.name) === k);
}

/** `name`, or the first of "name (2)", "name (3)"… no deck has yet. */
export function uniqueDeckName(decks: readonly Pick<Deck, 'id' | 'name'>[], name: string): string {
  const base = cleanDeckName(name) || 'Deck';
  if (!isDeckNameTaken(decks, base)) return base;
  for (let n = 2; ; n++) {
    const candidate = `${base} (${n})`;
    if (!isDeckNameTaken(decks, candidate)) return candidate;
  }
}

/** Why a deck can't be given this name (null: it can). */
export function deckNameError(decks: readonly Pick<Deck, 'id' | 'name'>[], name: string, exceptId?: string | null): string | null {
  const clean = cleanDeckName(name);
  if (!clean) return 'Give the deck a name.';
  if (isDeckNameTaken(decks, clean, exceptId)) return `You already have a deck called “${clean}”. Pick another name.`;
  return null;
}
