// Virtual binder (Collection → Binder): a set's cards laid out in pages of
// 9, 12 or 16 pockets, in card-number order, with an empty pocket for every
// card the user is missing. Port: OnePieceTCG/OnePieceTCG/Catalog/Binder.swift
// and android/app/src/main/java/com/chezley/onepiecetcg/domain/Binder.kt —
// change them together (tests: binder.test.ts ↔ BinderTests.swift ↔ BinderTest.kt).
//
// By default a pocket holds one card, whatever its printing: it shows the art
// the user owns, and when several arts are owned the one they picked
// (`BinderArt`, saved and included in the backup), else the first owned one
// in printing order (standard art first). With "alt arts as their own
// pockets" every printing gets a pocket of its own, right after its card.

import { baseIdOf, printingsOf } from './printings';
import type { Card } from './types';

/** Pockets on one binder page. */
export type PocketsPerPage = 9 | 12 | 16;

export const POCKETS_PER_PAGE: readonly PocketsPerPage[] = [9, 12, 16];

/** Columns of a binder page: 3×3 for 9 pockets, 4×3 for 12, 4×4 for 16. */
export function binderColumns(pockets: PocketsPerPage): number {
  return pockets === 9 ? 3 : 4;
}

export interface BinderOptions {
  pockets: PocketsPerPage;
  /** Every alternate art (and reprint) gets a pocket of its own. */
  altArts: boolean;
  /** Leave out the pockets of cards (or arts) the user doesn't own. */
  ownedOnly: boolean;
}

export const DEFAULT_BINDER_OPTIONS: BinderOptions = { pockets: 9, altArts: false, ownedOnly: false };

/**
 * The art the user picked per card for its pocket: base card ID -> printing
 * ID (`OP01-001` -> `OP01-001_p1`). Cards not listed show their first owned art.
 */
export type BinderArt = Record<string, string>;

type BinderCard = Pick<Card, 'id' | 'set' | 'variants'>;

/** One pocket of the binder. */
export interface BinderPocket {
  cardId: string;
  /** The art shown in the pocket (the card ID for the standard art). */
  printing: string;
  /** Copies owned: of the card (every art) or, for an alt-art pocket, of that art. 0 = an empty pocket. */
  owned: number;
  /**
   * The arts the user owns that could fill the pocket, in printing order. The
   * pocket offers to pick one when there are several. Empty for an alt-art pocket.
   */
  choices: string[];
}

/** The cards of a set, ordered by card number. */
export function binderCards<T extends BinderCard>(cards: readonly T[], set: string): T[] {
  return cards.filter((c) => c.set === set).sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
}

/** The printings of `card` the user owns copies of, in printing order. */
export function ownedPrintings(card: Pick<Card, 'id' | 'variants'>, ownedByPrinting: ReadonlyMap<string, number>): string[] {
  return printingsOf(card).filter((p) => (ownedByPrinting.get(p) ?? 0) > 0);
}

/**
 * The art a card's pocket shows: the art picked for it when the user owns it,
 * else the first owned art in printing order, else the standard art.
 */
export function pocketPrinting(
  card: Pick<Card, 'id' | 'variants'>,
  ownedByPrinting: ReadonlyMap<string, number>,
  art: BinderArt,
): string {
  const owned = ownedPrintings(card, ownedByPrinting);
  const picked = art[card.id];
  if (picked !== undefined && owned.includes(picked)) return picked;
  return owned[0] ?? card.id;
}

/**
 * The binder's pockets for `cards` (one set's, from `binderCards`), in order:
 * one per card, or with `altArts` one per printing. `ownedOnly` drops the
 * empty ones.
 */
export function binderPockets(
  cards: readonly Pick<Card, 'id' | 'variants'>[],
  ownedByPrinting: ReadonlyMap<string, number>,
  art: BinderArt,
  options: Pick<BinderOptions, 'altArts' | 'ownedOnly'>,
): BinderPocket[] {
  const pockets: BinderPocket[] = [];
  for (const card of cards) {
    if (options.altArts) {
      for (const printing of printingsOf(card)) {
        pockets.push({ cardId: card.id, printing, owned: ownedByPrinting.get(printing) ?? 0, choices: [] });
      }
    } else {
      const choices = ownedPrintings(card, ownedByPrinting);
      const owned = choices.reduce((sum, p) => sum + (ownedByPrinting.get(p) ?? 0), 0);
      pockets.push({ cardId: card.id, printing: pocketPrinting(card, ownedByPrinting, art), owned, choices });
    }
  }
  return options.ownedOnly ? pockets.filter((p) => p.owned > 0) : pockets;
}

/** Splits pockets into pages of `perPage`. Always at least one (possibly empty) page. */
export function binderPages<T>(pockets: readonly T[], perPage: number): T[][] {
  const size = Math.max(1, Math.floor(perPage));
  const pages: T[][] = [];
  for (let i = 0; i < pockets.length; i += size) pages.push(pockets.slice(i, i + size));
  return pages.length ? pages : [[]];
}

/** `page` kept within 0 ..< pageCount. */
export function clampPage(page: number, pageCount: number): number {
  return Math.min(Math.max(0, Math.floor(page) || 0), Math.max(0, pageCount - 1));
}

/** How many of the pockets are filled: "23 / 121". */
export function binderProgress(pockets: readonly Pick<BinderPocket, 'owned'>[]): { filled: number; total: number } {
  return { filled: pockets.filter((p) => p.owned > 0).length, total: pockets.length };
}

/**
 * The binder art after picking `printing` for `cardId`'s pocket. Picking the
 * standard art removes the entry (it is the default when owned), so the map
 * only holds real choices.
 */
export function withBinderArt(art: BinderArt, cardId: string, printing: string): BinderArt {
  const next = { ...art };
  if (printing === cardId) delete next[cardId];
  else next[cardId] = printing;
  return next;
}

/**
 * Binder art read from storage or a backup: entries that aren't an alternate
 * printing of their card (`OP01-001` -> `OP01-001_p1`) are dropped; null
 * when the value isn't an object of strings at all.
 */
export function parseBinderArt(value: unknown): BinderArt | null {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return null;
  const entries = Object.entries(value as Record<string, unknown>);
  if (!entries.every(([, v]) => typeof v === 'string')) return null;
  return Object.fromEntries(entries.filter(([k, v]) => v !== k && baseIdOf(v as string) === k)) as BinderArt;
}

/** The set the binder opens on: the first set (in catalog order) with a card the user owns, else the first set. */
export function defaultBinderSet(
  sets: readonly { code: string }[],
  cards: readonly Pick<Card, 'id' | 'set'>[],
  ownedTotals: ReadonlyMap<string, number>,
): string {
  const ownedSets = new Set(cards.filter((c) => (ownedTotals.get(c.id) ?? 0) > 0).map((c) => c.set));
  return (sets.find((s) => ownedSets.has(s.code)) ?? sets[0])?.code ?? '';
}
