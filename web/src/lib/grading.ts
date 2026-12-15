// Graded cards (slabs). Same logic as OnePieceTCG/OnePieceTCG/Catalog/Grading.swift
// on iOS and android/app/src/main/java/com/chezley/onepiecetcg/domain/Grading.kt
// on Android: change them together, and keep grading.test.ts, GradingTests.swift
// and GradingTest.kt on the same cases.
//
// A graded copy is its own collection entry (`OwnedCard.grading` set). It never
// merges with raw copies of the same card and printing, and slabs with a
// different company, grade or certification number are separate entries.
// Identical slabs without a certification number share an entry (quantity > 1).
// Totals (owned per card, deck building, playsets) still count graded copies.
import { printingOfEntry } from './collection';
import { printingRank } from './printings';
import { matchesQuery } from './search';
import type { Card, OwnedCard } from './types';

export const GRADING_COMPANIES = ['PSA', 'BGS', 'CGC', 'TAG', 'ARS', 'Other'] as const;
export type GradingCompany = (typeof GRADING_COMPANIES)[number];

export interface Grading {
  company: GradingCompany;
  /** The company's name when `company` is 'Other'. */
  companyName?: string;
  /** 1 to 10 in steps of 0.5. */
  grade: number;
  /** The slab's certification number. */
  certNumber?: string;
  /** BGS 10 Black Label. */
  blackLabel?: boolean;
}

const LABELS: Partial<Record<GradingCompany, Record<number, string>>> = {
  PSA: { 10: 'Gem Mint', 9: 'Mint', 8: 'NM-MT', 7: 'NM', 6: 'EX-MT', 5: 'EX', 4: 'VG-EX', 3: 'VG', 2: 'Good', 1.5: 'Fair', 1: 'Poor' },
  BGS: { 10: 'Pristine', 9.5: 'Gem Mint', 9: 'Mint', 8.5: 'NM-MT+', 8: 'NM-MT', 7: 'NM' },
  CGC: { 10: 'Pristine', 9.5: 'Gem Mint', 9: 'Mint', 8.5: 'NM/Mint+', 8: 'NM/Mint', 7: 'NM' },
};

/** A grade typed by the user ("9.5", "9,5", " 10 "): 1 to 10 in halves, or null. */
export function parseGrade(text: string): number | null {
  const t = text.trim().replace(',', '.');
  if (!/^\d+(\.\d+)?$/.test(t)) return null;
  const n = Number(t);
  if (n < 1 || n > 10 || Math.round(n * 2) !== n * 2) return null;
  return n;
}

/** "10", "9.5". */
export const formatGradeNumber = (grade: number) => (Number.isInteger(grade) ? String(grade) : grade.toFixed(1));

/** The company as shown: its name for 'Other' ("Other" when none was given). */
export function companyLabel(g: Pick<Grading, 'company' | 'companyName'>): string {
  return g.company === 'Other' ? g.companyName?.trim() || 'Other' : g.company;
}

/** The slab badge: "PSA 10", "BGS 9.5", "Beckett-like 8". */
export const formatGrading = (g: Grading) => `${companyLabel(g)} ${formatGradeNumber(g.grade)}`;

/** The grade's name where the company has one ("Gem Mint", "Black Label"), else null. */
export function gradeLabel(g: Grading): string | null {
  if (g.company === 'BGS' && g.grade === 10 && g.blackLabel) return 'Black Label';
  return LABELS[g.company]?.[g.grade] ?? null;
}

/** A grading in normal form (trimmed text, no empty fields, Black Label only on BGS 10), or null when invalid. */
export function normalizeGrading(g: Grading): Grading | null {
  if (!(GRADING_COMPANIES as readonly string[]).includes(g.company)) return null;
  if (parseGrade(String(g.grade)) === null) return null;
  const out: Grading = { company: g.company, grade: g.grade };
  const name = g.companyName?.trim();
  if (g.company === 'Other' && name) out.companyName = name;
  const cert = g.certNumber?.trim();
  if (cert) out.certNumber = cert;
  if (g.company === 'BGS' && g.grade === 10 && g.blackLabel) out.blackLabel = true;
  return out;
}

/** Identifies a grading: entries with the same key (and card and printing) are the same slab kind. */
export function gradingKey(g: Grading): string {
  return [g.company, g.companyName ?? '', formatGradeNumber(g.grade), g.certNumber ?? '', g.blackLabel ? 'BL' : ''].join('|');
}

/** Identifies a graded entry in the collection: card, printing and grading. */
export const gradedEntryKey = (o: OwnedCard) => `${o.cardId}|${printingOfEntry(o)}|${o.grading ? gradingKey(o.grading) : ''}`;

/**
 * Adds one graded copy of a printing (standard art by default). It joins an
 * identical slab without a certification number; a slab with a certification
 * number that is already in the collection isn't added twice.
 */
export function addGradedCopy(
  owned: OwnedCard[],
  cardId: string,
  grading: Grading,
  printing: string = cardId,
  now = new Date().toISOString(),
): OwnedCard[] {
  const g = normalizeGrading(grading);
  if (!g) return owned;
  const entry: OwnedCard = { cardId, condition: 'Near Mint', quantity: 1, dateAdded: now, grading: g };
  if (printing !== cardId) entry.printing = printing;
  const key = gradedEntryKey(entry);
  const same = owned.find((o) => o.grading && gradedEntryKey(o) === key);
  if (!same) return [...owned, entry];
  if (g.certNumber) return owned;
  return owned.map((o) => (o === same ? { ...o, quantity: o.quantity + 1 } : o));
}

/** Sets the copies of a graded entry (by `gradedEntryKey`); 0 or less removes it. */
export function setGradedQuantity(owned: OwnedCard[], key: string, quantity: number): OwnedCard[] {
  if (quantity <= 0 || !Number.isFinite(quantity)) return owned.filter((o) => !(o.grading && gradedEntryKey(o) === key));
  return owned.map((o) => (o.grading && gradedEntryKey(o) === key ? { ...o, quantity: Math.floor(quantity) } : o));
}

/**
 * Changes a graded entry's grading. When it then matches another slab without
 * a certification number, the two become one entry.
 */
export function editGrading(owned: OwnedCard[], key: string, grading: Grading): OwnedCard[] {
  const g = normalizeGrading(grading);
  const entry = owned.find((o) => o.grading && gradedEntryKey(o) === key);
  if (!g || !entry) return owned;
  const updated: OwnedCard = { ...entry, grading: g };
  const newKey = gradedEntryKey(updated);
  if (newKey === key) return owned.map((o) => (o === entry ? updated : o));
  const target = owned.find((o) => o !== entry && o.grading && gradedEntryKey(o) === newKey);
  if (!target) return owned.map((o) => (o === entry ? updated : o));
  if (g.certNumber) return owned; // that certification number is already in the collection
  return owned
    .filter((o) => o !== entry)
    .map((o) => (o === target ? { ...o, quantity: o.quantity + entry.quantity } : o));
}

/**
 * Turns one raw copy of a printing into a graded one (when the card comes back
 * from grading). Does nothing when there is no raw copy of that printing.
 */
export function gradeRawCopy(
  owned: OwnedCard[],
  cardId: string,
  grading: Grading,
  printing: string = cardId,
  now = new Date().toISOString(),
): OwnedCard[] {
  const raw = owned.filter((o) => !o.grading && o.cardId === cardId && printingOfEntry(o) === printing);
  if (!raw.length || !normalizeGrading(grading)) return owned;
  const added = addGradedCopy(owned, cardId, grading, printing, now);
  if (added === owned) return owned;
  // Take the copy from the last raw entry (raw entries of one printing are shown added together).
  const from = raw[raw.length - 1];
  return added.flatMap((o) => (o !== from ? [o] : o.quantity > 1 ? [{ ...o, quantity: o.quantity - 1 }] : []));
}

/** Raw (ungraded) copies of a card, optionally only of one printing. */
export function rawQuantityOf(owned: OwnedCard[], cardId: string, printing?: string): number {
  return owned
    .filter((o) => !o.grading && o.cardId === cardId && (printing === undefined || printingOfEntry(o) === printing))
    .reduce((sum, o) => sum + o.quantity, 0);
}

/** The graded entries of one card. */
export const gradedEntriesOf = (owned: OwnedCard[], cardId: string) => owned.filter((o) => o.grading && o.cardId === cardId);

export type GradedSort = 'grade' | 'company' | 'number' | 'name' | 'recent';
export type CompanyFilter = 'all' | GradingCompany;

export interface GradedRow {
  card: Card;
  printing: string;
  grading: Grading;
  quantity: number;
  dateAdded: string;
  /** `gradedEntryKey` of the entry. */
  key: string;
}

/**
 * The Graded section's rows: one per graded entry, for cards that match `query`
 * and companies that match `company`, sorted by grade (highest first), company,
 * card number, name or most recently added. Ties go by card number, then printing.
 */
export function gradedRows(
  owned: OwnedCard[],
  cardsById: Map<string, Card>,
  query: string,
  sort: GradedSort,
  company: CompanyFilter = 'all',
): GradedRow[] {
  const rows: GradedRow[] = [];
  for (const o of owned) {
    if (!o.grading || o.quantity <= 0) continue;
    if (company !== 'all' && o.grading.company !== company) continue;
    const card = cardsById.get(o.cardId);
    if (!card || !matchesQuery(card, query)) continue;
    rows.push({ card, printing: printingOfEntry(o), grading: o.grading, quantity: o.quantity, dateAdded: o.dateAdded, key: gradedEntryKey(o) });
  }
  const byNumber = (a: GradedRow, b: GradedRow) =>
    a.card.id.localeCompare(b.card.id) || printingRank(a.printing) - printingRank(b.printing) || a.key.localeCompare(b.key);
  return rows.sort((a, b) => {
    switch (sort) {
      case 'grade':
        return b.grading.grade - a.grading.grade || Number(!!b.grading.blackLabel) - Number(!!a.grading.blackLabel) || byNumber(a, b);
      case 'company':
        return companyLabel(a.grading).localeCompare(companyLabel(b.grading)) || b.grading.grade - a.grading.grade || byNumber(a, b);
      case 'name':
        return a.card.name.localeCompare(b.card.name) || byNumber(a, b);
      case 'recent':
        return b.dateAdded.localeCompare(a.dateAdded) || byNumber(a, b);
      default:
        return byNumber(a, b);
    }
  });
}

/** Validates a stored or imported grading: undefined when absent, null when it has the wrong shape. */
export function parseGrading(value: unknown): Grading | undefined | null {
  if (value === undefined || value === null) return undefined;
  if (typeof value !== 'object' || Array.isArray(value)) return null;
  const v = value as Record<string, unknown>;
  if (typeof v.company !== 'string' || typeof v.grade !== 'number') return null;
  for (const k of ['companyName', 'certNumber'] as const) if (v[k] !== undefined && v[k] !== null && typeof v[k] !== 'string') return null;
  if (v.blackLabel !== undefined && v.blackLabel !== null && typeof v.blackLabel !== 'boolean') return null;
  return normalizeGrading({
    company: v.company as GradingCompany,
    grade: v.grade,
    companyName: (v.companyName as string | null) ?? undefined,
    certNumber: (v.certNumber as string | null) ?? undefined,
    blackLabel: v.blackLabel === true,
  });
}
