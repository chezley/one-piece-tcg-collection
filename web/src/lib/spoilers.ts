// Spoilers: the next sets Bandai has announced (release dates, contents,
// product and feature art) and, once Bandai lists them, their revealed cards.
// Built daily by tools/fetch_spoilers.py.
// Shared logic, ported to iOS in OnePieceTCG/OnePieceTCG/Spoilers/Spoilers.swift;
// tests mirror spoilers.test.ts (OnePieceTCGTests/SpoilersTests.swift).
import type { Card } from './types';

export interface SpoilerCard {
  id: string;
  name: string;
  rarity: string;
  category: string;
  colors: string[];
  cost: number | null;
  life: number | null;
  power: number | null;
  counter: number | null;
  attribute: string | null;
  traits: string[];
  effect: string | null;
  trigger: string | null;
  imageURL: string | null;
}

export interface SpoilerImage {
  /** Name the website mirrors it under: `art/<id>.webp` (tools/fetch_card_art.py). */
  id: string;
  url: string;
}

export interface SpoilerSet {
  /** Card-ID prefix, `OP19`. */
  id: string;
  /** Product code, `OP-19`. */
  code: string;
  name: string;
  /** "Booster Pack", "Extra Booster", "Starter Deck"… */
  kind: string;
  /** `YYYY-MM-DD`. */
  releaseDate: string;
  preReleaseDate: string | null;
  price: string | null;
  /** "126+1 types in total" (boosters) or the deck's contents. */
  contents: string | null;
  description: string | null;
  highlights: string[];
  images: SpoilerImage[];
  /** Official product page. */
  url: string;
  /** Revealed cards not yet in the catalog, by card ID. */
  cards: SpoilerCard[];
}

export interface SpoilerDataset {
  generatedAt: string;
  sets: SpoilerSet[];
}

export const EMPTY_SPOILERS: SpoilerDataset = { generatedAt: '', sets: [] };

/** Today's date in the user's time zone, `YYYY-MM-DD`. */
export function todayISO(now: Date = new Date()): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
}

function dayNumber(day: string): number {
  const [y, m, d] = day.split('-').map(Number);
  return Math.round(Date.UTC(y, m - 1, d) / 86_400_000);
}

/** Whole days from `today` to `day` (both `YYYY-MM-DD`); negative once it's past. */
export function daysUntil(day: string, today: string): number {
  return dayNumber(day) - dayNumber(today);
}

/** "Out today", "Tomorrow", "In 16 days" or "Out now". */
export function countdownLabel(day: string, today: string): string {
  const n = daysUntil(day, today);
  if (n < 0) return 'Out now';
  if (n === 0) return 'Out today';
  if (n === 1) return 'Tomorrow';
  return `In ${n} days`;
}

/** Sets not released before `today`, soonest first (ties by code). */
export function upcomingSets(sets: SpoilerSet[], today: string): SpoilerSet[] {
  return sets
    .filter((s) => s.releaseDate >= today)
    .sort((a, b) => (a.releaseDate === b.releaseDate ? a.code.localeCompare(b.code) : a.releaseDate < b.releaseDate ? -1 : 1));
}

/** Card types in a booster from its contents: "126+1 types in total" → 127; null if not stated. */
export function totalTypes(contents: string | null): number | null {
  const m = contents?.match(/(\d+(?:\s*\+\s*\d+)*)\s*types/i);
  if (!m) return null;
  return m[1].split('+').reduce((sum, n) => sum + Number(n.trim()), 0);
}

/** "12 of 127 cards revealed", "3 cards revealed" or "No cards revealed yet". */
export function revealLabel(set: SpoilerSet): string {
  const n = set.cards.length;
  if (n === 0) return 'No cards revealed yet';
  const total = totalTypes(set.contents);
  const noun = n === 1 ? 'card' : 'cards';
  return total && total >= n ? `${n} of ${total} ${noun} revealed` : `${n} ${noun} revealed`;
}

/**
 * Revealed cards matching every word of `query` (name, ID, category, trait or
 * effect; case-insensitive) and, if given, a color. Sorted by card ID.
 */
export function filterSpoilerCards(cards: SpoilerCard[], query: string, color: string | null = null): SpoilerCard[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  return cards
    .filter((c) => {
      if (color && !c.colors.includes(color)) return false;
      if (words.length === 0) return true;
      const haystack = [c.name, c.id, c.category, ...c.traits, c.effect ?? '', c.trigger ?? ''].join(' ').toLowerCase();
      return words.every((w) => haystack.includes(w));
    })
    .sort((a, b) => a.id.localeCompare(b.id));
}

/** A revealed card as a catalog `Card`, so the usual card tiles can show it. */
export function spoilerAsCard(c: SpoilerCard, set: SpoilerSet): Card {
  return {
    id: c.id,
    name: c.name,
    set: set.id,
    rarity: c.rarity,
    category: c.category,
    colors: c.colors,
    cost: c.cost,
    life: c.life,
    power: c.power,
    counter: c.counter,
    attribute: c.attribute,
    traits: c.traits,
    effect: c.effect,
    trigger: c.trigger,
    image: c.imageURL,
    variants: [],
    products: [set.code],
  };
}
