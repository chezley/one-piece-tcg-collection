// Graded-card cert lookup (ticket #211). Same logic as
// OnePieceTCG/OnePieceTCG/Catalog/CertLookup.swift on iOS and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/CertLookup.kt on Android:
// change them together, and keep certLookup.test.ts, CertLookupTests.swift and
// CertLookupTest.kt on the same cases.
//
// When the scanner reads a PSA slab's label (cardScan.ts → parseSlabLabel) with a
// cert number, it asks the website's /api/cert/psa/<cert> (worker/cert.ts, which
// holds the PSA token; the apps call https://logposedeck.com's) for the cert's
// details. The answer fills in the grade and cert number, picks the card from PSA's
// card number, and narrows the art from PSA's variety ("PARALLEL", "ALTERNATE ART",
// "MANGA", "SP"…). When the lookup fails (offline, unknown cert, PSA's daily limit)
// the scanner keeps what it read from the label and the art match. Only PSA has a
// public API: BGS, CGC, TAG and ARS slabs are read from the label alone.
import { matchCardIds, type SlabReading } from './cardScan';
import type { Grading } from './grading';
import { printingsOf } from './printings';
import type { Card } from './types';

/** /api/cert/psa/<cert>'s answer. grade is null when PSA gives none (e.g. "AUTHENTIC"). */
export interface CertInfo {
  company: 'PSA';
  certNumber: string;
  grade: number | null;
  gradeLabel: string;
  year: string;
  brand: string;
  category: string;
  cardNumber: string;
  subject: string;
  variety: string;
}

/** The website's lookup path for a PSA cert. */
export const certLookupPath = (certNumber: string) => `/api/cert/psa/${certNumber}`;

/** Whether a slab reading can be looked up: a PSA label with a 7 to 12 digit cert number. */
export function canLookUpCert(reading: SlabReading | null | undefined): boolean {
  return reading?.company === 'PSA' && /^[0-9]{7,12}$/.test(reading.certNumber ?? '');
}

/** The endpoint's JSON as CertInfo; null when it isn't a cert (an error answer, junk). */
export function parseCertInfo(body: unknown): CertInfo | null {
  if (!body || typeof body !== 'object') return null;
  const o = body as Record<string, unknown>;
  if (o.company !== 'PSA' || typeof o.certNumber !== 'string' || !o.certNumber) return null;
  const s = (k: string) => (typeof o[k] === 'string' ? (o[k] as string).trim() : '');
  const g = o.grade;
  const grade = typeof g === 'number' && g >= 1 && g <= 10 && Math.round(g * 2) === g * 2 ? g : null;
  return {
    company: 'PSA',
    certNumber: o.certNumber,
    grade,
    gradeLabel: s('gradeLabel'),
    year: s('year'),
    brand: s('brand'),
    category: s('category'),
    cardNumber: s('cardNumber'),
    subject: s('subject'),
    variety: s('variety'),
  };
}

/** The catalog card PSA's card number names ("OP01-120", "OP01 120"), or null. */
export function certCardId(info: CertInfo, catalogIds: ReadonlySet<string>): string | null {
  return matchCardIds(info.cardNumber, catalogIds)[0] ?? null;
}

/** The slab's grading: PSA's grade and cert, the label's grade when PSA gives no number. */
export function certGrading(info: CertInfo, reading?: SlabReading | null): Grading {
  return { company: 'PSA', grade: info.grade ?? reading?.grade ?? 10, certNumber: info.certNumber };
}

// Varieties naming a special alt-art rarity (printings.ts ALT_ART_RARITIES), checked in order.
const RARITY_VARIETIES: Array<[string, RegExp]> = [
  ['MR', /MANGA/],
  ['TR', /TREASURE/],
  ['JDG', /JUDGE/],
  ['PRE', /PRE-?\s?RELEASE/],
  ['CS', /CHAMPIONSHIP/],
  ['STP', /STORE|\bSTP\b/],
  ['SP', /\bSP\b|SPECIAL/],
];
const PARALLEL_VARIETY = /\bALT\b|ALTERNATE|PARALLEL|\bAA\b/;
const SPECIAL_CODES = new Set(RARITY_VARIETIES.map(([code]) => code).concat('UP'));

type Printable = Pick<Card, 'id' | 'variants'> & Partial<Pick<Card, 'variantRarities'>>;

const isParallel = (p: string) => /_p\d+$/.test(p);
const parallelNumber = (p: string) => Number(/_p(\d+)$/.exec(p)?.[1] ?? 0);

/**
 * A card with more than one manga parallel (OP13's Luffy, Ace and Sabo: the
 * manga art and its red version, both "MR"): "RED MANGA…" is the later ones,
 * plain "MANGA…" the first (with its reprints).
 */
function mangaByRed(manga: string[], variety: string): string[] {
  const parallels = manga.filter(isParallel);
  if (parallels.length < 2) return manga;
  const first = parallels.reduce((a, b) => (parallelNumber(b) < parallelNumber(a) ? b : a));
  const red = /\bRED\b/.test(variety);
  return manga.filter((p) => (isParallel(p) && p !== first) === red);
}

/**
 * The printings PSA's variety allows, standard art first; empty when the
 * variety says nothing the catalog can match (then any printing may be it).
 * No variety is the standard art (or a reprint of it); "PARALLEL" / "ALT ART"
 * a plain parallel; "MANGA", "SP", "TREASURE"… that alt-art rarity ("RED
 * MANGA" the red manga art). A rarity the card has no printing of falls back
 * to the parallel rule ("MANGA ALTERNATE ART" is still an alt art).
 */
export function certPrintings(card: Printable, variety: string): string[] {
  const all = printingsOf(card);
  const v = variety.toUpperCase().trim();
  const rarity = (p: string) => card.variantRarities?.[p];
  if (!v) return all.filter((p) => !isParallel(p));
  const code = RARITY_VARIETIES.find(([, re]) => re.test(v))?.[0];
  if (code) {
    const special = all.filter((p) => rarity(p) === code);
    if (special.length > 0) return code === 'MR' ? mangaByRed(special, v) : special;
  }
  if (PARALLEL_VARIETY.test(v)) {
    const parallels = all.filter(isParallel);
    const plain = parallels.filter((p) => !SPECIAL_CODES.has(rarity(p) ?? ''));
    return plain.length > 0 ? plain : parallels;
  }
  return [];
}

/**
 * Which printings the scanner chooses from: those PSA's variety allows (sure
 * when it's just one), else all of the card's printings. Without PSA's answer
 * (the lookup failed, or not a PSA slab) the variety read off the label is
 * used instead, when one was read.
 */
export function certPrintingChoice(
  card: Printable,
  info: CertInfo | null,
  reading?: SlabReading | null,
): { printings: string[]; certain: boolean } {
  const variety = info ? info.variety : reading?.variety;
  const allowed = variety !== undefined ? certPrintings(card, variety) : [];
  if (allowed.length === 0) return { printings: printingsOf(card), certain: false };
  return { printings: allowed, certain: allowed.length === 1 };
}

/** One line for the confirm sheet: "2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL". */
export function certSummary(info: CertInfo): string {
  return [info.year, info.brand, info.subject, info.variety].filter((s) => s).join(' · ');
}

/**
 * Asks `origin`'s /api/cert/psa/<cert> (same origin on the website). Null when
 * the cert isn't found or the lookup fails in any way, so the scanner falls back
 * to the label.
 */
export async function lookUpCert(certNumber: string, fetchFn: typeof fetch = fetch, origin = '', timeoutMs = 6000): Promise<CertInfo | null> {
  const controller = typeof AbortController === 'undefined' ? null : new AbortController();
  const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;
  try {
    const res = await fetchFn(`${origin}${certLookupPath(certNumber)}`, { signal: controller?.signal, headers: { Accept: 'application/json' } });
    if (!res.ok) return null;
    return parseCertInfo(await res.json());
  } catch {
    return null;
  } finally {
    if (timer) clearTimeout(timer);
  }
}
