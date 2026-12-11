import { describe, expect, it } from 'vitest';
import {
  binderCards,
  binderColumns,
  binderPages,
  binderPockets,
  binderProgress,
  clampPage,
  defaultBinderSet,
  ownedPrintings,
  parseBinderArt,
  pocketPrinting,
  withBinderArt,
} from './binder';

// Same cases as OnePieceTCGTests/BinderTests.swift and android/.../domain/BinderTest.kt.
const card = (id: string, set: string, variants: string[] = []) => ({ id, set, variants });

const A = card('OP01-001', 'OP01', ['OP01-001_r1', 'OP01-001_p1']);
const B = card('OP01-002', 'OP01');
const C = card('OP01-003', 'OP01', ['OP01-003_p1', 'OP01-003_p2']);
const X = card('OP02-001', 'OP02');
const CARDS = [C, X, A, B];

describe('binder', () => {
  it('lays pages out 3×3, 4×3 and 4×4', () => {
    expect(binderColumns(9)).toBe(3);
    expect(binderColumns(12)).toBe(4);
    expect(binderColumns(16)).toBe(4);
  });

  it("takes a set's cards in card-number order", () => {
    expect(binderCards(CARDS, 'OP01').map((c) => c.id)).toEqual(['OP01-001', 'OP01-002', 'OP01-003']);
    expect(binderCards(CARDS, 'OP02').map((c) => c.id)).toEqual(['OP02-001']);
    expect(binderCards(CARDS, 'EB01')).toEqual([]);
  });

  it('lists owned printings in printing order', () => {
    const owned = new Map([
      ['OP01-001_r1', 1],
      ['OP01-001_p1', 2],
      ['OP01-001', 0],
    ]);
    expect(ownedPrintings(A, owned)).toEqual(['OP01-001_p1', 'OP01-001_r1']);
  });

  it('fills a pocket with the picked art, else the first owned, else the standard art', () => {
    const owned = new Map([
      ['OP01-003', 1],
      ['OP01-003_p2', 1],
    ]);
    expect(pocketPrinting(C, owned, {})).toBe('OP01-003');
    expect(pocketPrinting(C, owned, { 'OP01-003': 'OP01-003_p2' })).toBe('OP01-003_p2');
    // A picked art the user no longer owns falls back.
    expect(pocketPrinting(C, owned, { 'OP01-003': 'OP01-003_p1' })).toBe('OP01-003');
    expect(pocketPrinting(C, new Map([['OP01-003_p2', 1]]), {})).toBe('OP01-003_p2');
    expect(pocketPrinting(C, new Map(), { 'OP01-003': 'OP01-003_p1' })).toBe('OP01-003');
  });

  it('makes one pocket per card, empty when missing', () => {
    const owned = new Map([
      ['OP01-001_p1', 2],
      ['OP01-001', 1],
      ['OP01-003_p2', 1],
    ]);
    const cards = binderCards(CARDS, 'OP01');
    expect(binderPockets(cards, owned, { 'OP01-001': 'OP01-001_p1' }, { altArts: false, ownedOnly: false })).toEqual([
      { cardId: 'OP01-001', printing: 'OP01-001_p1', owned: 3, choices: ['OP01-001', 'OP01-001_p1'] },
      { cardId: 'OP01-002', printing: 'OP01-002', owned: 0, choices: [] },
      { cardId: 'OP01-003', printing: 'OP01-003_p2', owned: 1, choices: ['OP01-003_p2'] },
    ]);
    expect(binderPockets(cards, owned, {}, { altArts: false, ownedOnly: true }).map((p) => p.cardId)).toEqual([
      'OP01-001',
      'OP01-003',
    ]);
  });

  it('gives every art its own pocket with alt arts on', () => {
    const owned = new Map([
      ['OP01-001_r1', 1],
      ['OP01-003', 2],
    ]);
    const cards = binderCards(CARDS, 'OP01');
    const pockets = binderPockets(cards, owned, { 'OP01-003': 'OP01-003_p1' }, { altArts: true, ownedOnly: false });
    expect(pockets.map((p) => [p.printing, p.owned])).toEqual([
      ['OP01-001', 0],
      ['OP01-001_p1', 0],
      ['OP01-001_r1', 1],
      ['OP01-002', 0],
      ['OP01-003', 2],
      ['OP01-003_p1', 0],
      ['OP01-003_p2', 0],
    ]);
    expect(pockets.every((p) => p.choices.length === 0)).toBe(true);
    expect(binderPockets(cards, owned, {}, { altArts: true, ownedOnly: true }).map((p) => p.printing)).toEqual([
      'OP01-001_r1',
      'OP01-003',
    ]);
    expect(binderProgress(pockets)).toEqual({ filled: 2, total: 7 });
  });

  it('splits pockets into pages, always at least one', () => {
    const items = Array.from({ length: 20 }, (_, i) => i);
    expect(binderPages(items, 9).map((p) => p.length)).toEqual([9, 9, 2]);
    expect(binderPages(items, 12).map((p) => p.length)).toEqual([12, 8]);
    expect(binderPages(items, 16).map((p) => p.length)).toEqual([16, 4]);
    expect(binderPages(items.slice(0, 9), 9).map((p) => p.length)).toEqual([9]);
    expect(binderPages([], 9)).toEqual([[]]);
  });

  it('keeps the page in range', () => {
    expect(clampPage(-1, 3)).toBe(0);
    expect(clampPage(1, 3)).toBe(1);
    expect(clampPage(5, 3)).toBe(2);
    expect(clampPage(2, 0)).toBe(0);
  });

  it('stores only real art choices', () => {
    let art = withBinderArt({}, 'OP01-001', 'OP01-001_p1');
    expect(art).toEqual({ 'OP01-001': 'OP01-001_p1' });
    art = withBinderArt(art, 'OP01-003', 'OP01-003_p2');
    art = withBinderArt(art, 'OP01-001', 'OP01-001');
    expect(art).toEqual({ 'OP01-003': 'OP01-003_p2' });
  });

  it('reads saved art choices, dropping the ones that are not an alt art of their card', () => {
    expect(
      parseBinderArt({ 'OP01-001': 'OP01-001_p1', 'OP01-002': 'OP01-002', 'OP01-003': 'OP01-004_p1', 'OP01-005': 'OP01-005_r2' }),
    ).toEqual({ 'OP01-001': 'OP01-001_p1', 'OP01-005': 'OP01-005_r2' });
    expect(parseBinderArt({})).toEqual({});
    expect(parseBinderArt({ 'OP01-001': 3 })).toBeNull();
    expect(parseBinderArt(['OP01-001_p1'])).toBeNull();
    expect(parseBinderArt(null)).toBeNull();
    expect(parseBinderArt('x')).toBeNull();
  });

  it('opens on the first set with an owned card', () => {
    const sets = [{ code: 'EB01' }, { code: 'OP01' }, { code: 'OP02' }];
    expect(defaultBinderSet(sets, CARDS, new Map([['OP02-001', 1]]))).toBe('OP02');
    expect(defaultBinderSet(sets, CARDS, new Map([['OP02-001', 1], ['OP01-002', 2]]))).toBe('OP01');
    expect(defaultBinderSet(sets, CARDS, new Map())).toBe('EB01');
    expect(defaultBinderSet([], CARDS, new Map())).toBe('');
  });
});
