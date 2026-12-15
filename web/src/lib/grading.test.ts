import { describe, expect, it } from 'vitest';
import { parseBackup } from './backup';
import { collectionRows, quantityOf, setOwnedQuantity, totalsByCard } from './collection';
import {
  addGradedCopy,
  editGrading,
  formatGrading,
  gradeLabel,
  gradeRawCopy,
  gradedEntryKey,
  gradedRows,
  parseGrade,
  rawQuantityOf,
  setGradedQuantity,
} from './grading';
import { mergeCollection, normalizeCollection } from './sync';
import type { Card, OwnedCard } from './types';

// Same cases as OnePieceTCGTests/GradingTests.swift and android/.../domain/GradingTest.kt.
const card = (id: string, name: string) => ({ id, name, traits: [] as string[] }) as unknown as Card;
const cards = new Map([card('A', 'Zoro'), card('B', 'Luffy')].map((c) => [c.id, c]));

describe('grading', () => {
  it('parses grades in halves from 1 to 10', () => {
    expect(parseGrade('10')).toBe(10);
    expect(parseGrade(' 9.5 ')).toBe(9.5);
    expect(parseGrade('9,5')).toBe(9.5);
    expect(parseGrade('1')).toBe(1);
    expect(parseGrade('9.3')).toBeNull();
    expect(parseGrade('11')).toBeNull();
    expect(parseGrade('0.5')).toBeNull();
    expect(parseGrade('ten')).toBeNull();
    expect(parseGrade('')).toBeNull();
  });

  it('formats the badge and the grade name', () => {
    expect(formatGrading({ company: 'PSA', grade: 10 })).toBe('PSA 10');
    expect(formatGrading({ company: 'BGS', grade: 9.5 })).toBe('BGS 9.5');
    expect(formatGrading({ company: 'Other', companyName: ' SGC ', grade: 8 })).toBe('SGC 8');
    expect(formatGrading({ company: 'Other', grade: 7 })).toBe('Other 7');
    expect(gradeLabel({ company: 'PSA', grade: 10 })).toBe('Gem Mint');
    expect(gradeLabel({ company: 'BGS', grade: 10 })).toBe('Pristine');
    expect(gradeLabel({ company: 'BGS', grade: 10, blackLabel: true })).toBe('Black Label');
    expect(gradeLabel({ company: 'CGC', grade: 10 })).toBe('Pristine');
    expect(gradeLabel({ company: 'TAG', grade: 10 })).toBeNull();
  });

  it('keeps graded and raw copies apart, and counts both in totals', () => {
    let owned = setOwnedQuantity([], 'A', 2, undefined, 't1');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 10 }, undefined, 't2');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 10 }, undefined, 't3'); // same slab kind, no cert: joins
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 9 }, undefined, 't4');
    owned = addGradedCopy(owned, 'A', { company: 'BGS', grade: 9.5, certNumber: '123' }, 'A_p1', 't5');
    owned = addGradedCopy(owned, 'A', { company: 'BGS', grade: 9.5, certNumber: '123' }, 'A_p1', 't6'); // same cert: not twice
    expect(owned).toHaveLength(4);
    expect(quantityOf(owned, 'A')).toBe(6);
    expect(totalsByCard(owned).get('A')).toBe(6);
    expect(rawQuantityOf(owned, 'A')).toBe(2);
    // Raw edits never touch graded copies.
    owned = setOwnedQuantity(owned, 'A', 3, undefined, 't7');
    expect(rawQuantityOf(owned, 'A')).toBe(3);
    expect(quantityOf(owned, 'A')).toBe(7);
    owned = setOwnedQuantity(owned, 'A', 0);
    expect(quantityOf(owned, 'A')).toBe(4);
    expect(owned.every((o) => o.grading)).toBe(true);
  });

  it('lists graded entries as their own Collection rows', () => {
    let owned = setOwnedQuantity([], 'A', 2, undefined, 't1');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 9 }, undefined, 't2');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 10 }, undefined, 't3');
    const rows = collectionRows(owned, cards, '', 'number');
    expect(rows.map((r) => [r.quantity, r.grading ? formatGrading(r.grading) : 'raw'])).toEqual([
      [2, 'raw'],
      [1, 'PSA 10'],
      [1, 'PSA 9'],
    ]);
  });

  it('grades a raw copy, edits and removes graded entries', () => {
    let owned = setOwnedQuantity([], 'A', 2, undefined, 't1');
    owned = gradeRawCopy(owned, 'A', { company: 'CGC', grade: 9 }, undefined, 't2');
    expect(rawQuantityOf(owned, 'A')).toBe(1);
    expect(quantityOf(owned, 'A')).toBe(2);
    expect(gradeRawCopy(owned, 'A', { company: 'CGC', grade: 9 }, 'A_p1')).toBe(owned); // no raw copy of that printing
    const key = gradedEntryKey(owned.find((o) => o.grading)!);
    owned = editGrading(owned, key, { company: 'CGC', grade: 9.5, certNumber: ' 42 ' });
    const edited = owned.find((o) => o.grading)!;
    expect(edited.grading).toEqual({ company: 'CGC', grade: 9.5, certNumber: '42' });
    expect(edited.dateAdded).toBe('t2');
    // Editing into an identical slab without a cert joins it.
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 8 }, undefined, 't3');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 7 }, undefined, 't4');
    const psa7 = gradedEntryKey(owned.find((o) => o.grading?.grade === 7)!);
    owned = editGrading(owned, psa7, { company: 'PSA', grade: 8 });
    expect(owned.find((o) => o.grading?.grade === 8)?.quantity).toBe(2);
    owned = setGradedQuantity(owned, gradedEntryKey(edited), 0);
    expect(owned.filter((o) => o.grading)).toHaveLength(1);
  });

  it('sorts and filters the Graded section', () => {
    let owned: OwnedCard[] = [];
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 9 }, undefined, 't1');
    owned = addGradedCopy(owned, 'B', { company: 'BGS', grade: 10, blackLabel: true }, undefined, 't2');
    owned = addGradedCopy(owned, 'B', { company: 'BGS', grade: 10 }, undefined, 't3');
    owned = addGradedCopy(owned, 'A', { company: 'CGC', grade: 9.5 }, undefined, 't4');
    owned = setOwnedQuantity(owned, 'A', 3, undefined, 't5'); // raw: not listed
    const show = (rows: ReturnType<typeof gradedRows>) => rows.map((r) => `${r.card.id} ${formatGrading(r.grading)}${r.grading.blackLabel ? ' BL' : ''}`);
    expect(show(gradedRows(owned, cards, '', 'grade'))).toEqual(['B BGS 10 BL', 'B BGS 10', 'A CGC 9.5', 'A PSA 9']);
    expect(show(gradedRows(owned, cards, '', 'company'))).toEqual(['B BGS 10', 'B BGS 10 BL', 'A CGC 9.5', 'A PSA 9']);
    expect(show(gradedRows(owned, cards, '', 'recent'))).toEqual(['A CGC 9.5', 'B BGS 10', 'B BGS 10 BL', 'A PSA 9']);
    expect(show(gradedRows(owned, cards, '', 'name'))).toEqual(['B BGS 10', 'B BGS 10 BL', 'A CGC 9.5', 'A PSA 9']);
    expect(show(gradedRows(owned, cards, '', 'number', 'PSA'))).toEqual(['A PSA 9']);
    expect(show(gradedRows(owned, cards, 'luffy', 'number'))).toHaveLength(2);
  });

  it('carries grading through a backup and sync', () => {
    let owned = setOwnedQuantity([], 'A', 1, undefined, '2026-01-01T00:00:00.000Z');
    owned = addGradedCopy(owned, 'A', { company: 'PSA', grade: 10, certNumber: '99' }, undefined, '2026-01-02T00:00:00.000Z');
    owned = addGradedCopy(owned, 'A', { company: 'Other', companyName: 'SGC', grade: 8.5 }, 'A_p1', '2026-01-03T00:00:00.000Z');
    const text = JSON.stringify({ app: 'one-piece-tcg', version: '5.0.0', exportedAt: 'now', collection: owned, decks: [] });
    expect(parseBackup(text).collection).toEqual(owned);
    // A grading with the wrong shape fails the file, as in the apps' typed decoders.
    const bad = JSON.stringify({ app: 'one-piece-tcg', version: '5.0.0', exportedAt: 'now', collection: [{ ...owned[1], grading: { company: 'PSA', grade: '10' } }], decks: [] });
    expect(() => parseBackup(bad)).toThrow();
    // Sync keeps graded and raw entries apart.
    expect(normalizeCollection(owned)).toHaveLength(3);
    const remote = addGradedCopy(owned, 'A', { company: 'PSA', grade: 9 }, undefined, '2026-01-04T00:00:00.000Z');
    const merged = mergeCollection(owned, owned, remote);
    expect(merged.filter((o) => o.grading)).toHaveLength(3);
    expect(merged.filter((o) => !o.grading).map((o) => o.quantity)).toEqual([1]);
  });
});
