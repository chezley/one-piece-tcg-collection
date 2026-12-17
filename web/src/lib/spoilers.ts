// Spoilers: the next sets Bandai has announced (release dates, contents,
// product and feature art), their card list (cards from Bandai's card list
// merged with the featured cards on Bandai's reveal site) and links to Bandai.
// Built daily by tools/fetch_spoilers.py.
// Shared logic, ported to iOS in OnePieceTCG/OnePieceTCG/Spoilers/Spoilers.swift;
// tests mirror spoilers.test.ts (OnePieceTCGTests/SpoilersTests.swift).
import { COLORS, type Card } from './types';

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
  /** Where an unofficial spoiler came from ("cardkaizoku.com", "optcg.gg"); absent for Bandai's own card list. */
  source?: string | null;
  /** The card's page at that source. */
  sourceURL?: string | null;
}

export interface SpoilerImage {
  /** Name the website mirrors it under: `art/<id>.webp` (tools/fetch_card_art.py). */
  id: string;
  url: string;
}

/** A card featured on Bandai's reveal site for the set (before it has full card data). */
export interface SpoilerReveal {
  id: string;
  name: string;
  /** Bandai's line about it ("Now Available as a Super Leader Alt-Art Card!"). */
  caption: string | null;
  image: SpoilerImage | null;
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
  /** Bandai's reveal site for the set, once it has one. Absent in older data. */
  revealURL?: string | null;
  /** The set on Bandai's card list, once it's listed. Absent in older data. */
  cardListURL?: string | null;
  /** OPTCG.GG's spoiler page, when `cards` includes its spoilers. Absent in older data. */
  communityURL?: string | null;
  /** Card Kaizoku's spoiler page for the set, when `cards` includes its spoilers. Absent in older data. */
  kaizokuURL?: string | null;
  /** Cards from Bandai's card list not yet in the catalog, by card ID. */
  cards: SpoilerCard[];
  /** Cards featured on the reveal site, in Bandai's order. Absent in older data. */
  reveals?: SpoilerReveal[];
}

/** One row of a set's card list: full card data, a reveal-site feature, or both. */
export interface SpoilerEntry {
  id: string;
  name: string;
  card: SpoilerCard | null;
  reveal: SpoilerReveal | null;
}

export interface SpoilerLink {
  label: string;
  url: string;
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

/**
 * The set's card list: every card from Bandai's card list plus every card
 * featured on its reveal site, one row per card number, sorted by number.
 */
export function cardList(set: SpoilerSet): SpoilerEntry[] {
  const byId = new Map<string, SpoilerEntry>();
  for (const c of set.cards) byId.set(c.id, { id: c.id, name: c.name, card: c, reveal: null });
  for (const r of set.reveals ?? []) {
    const entry = byId.get(r.id);
    if (entry) entry.reveal = r;
    else byId.set(r.id, { id: r.id, name: r.name, card: null, reveal: r });
  }
  return [...byId.values()].sort((a, b) => a.id.localeCompare(b.id));
}

/** Display names of unofficial spoiler sources. */
export const SOURCE_NAMES: Record<string, string> = { 'cardkaizoku.com': 'Card Kaizoku', 'optcg.gg': 'OPTCG.GG' };

/** "Card Kaizoku" or "OPTCG.GG" for a card from an unofficial source, null for Bandai's own data. */
export function sourceName(card: SpoilerCard | null): string | null {
  if (!card?.source) return null;
  return SOURCE_NAMES[card.source] ?? card.source;
}

/**
 * Links for the set: Bandai's reveal site and card list when they exist, its
 * product page, and the community spoiler pages (Card Kaizoku, OPTCG.GG) whose cards are used.
 */
export function setLinks(set: SpoilerSet): SpoilerLink[] {
  const links: SpoilerLink[] = [];
  if (set.revealURL) links.push({ label: "Bandai's reveal site", url: set.revealURL });
  if (set.cardListURL) links.push({ label: "Bandai's card list", url: set.cardListURL });
  links.push({ label: 'Official product page', url: set.url });
  if (set.kaizokuURL) links.push({ label: 'Spoilers on Card Kaizoku', url: set.kaizokuURL });
  if (set.communityURL) links.push({ label: 'Spoilers on OPTCG.GG', url: set.communityURL });
  return links;
}

/** "12 of 127 cards revealed", "3 cards revealed" or "No cards revealed yet". */
export function revealLabel(set: SpoilerSet): string {
  const n = cardList(set).length;
  if (n === 0) return 'No cards revealed yet';
  const total = totalTypes(set.contents);
  const noun = n === 1 ? 'card' : 'cards';
  return total && total >= n ? `${n} of ${total} ${noun} revealed` : `${n} ${noun} revealed`;
}

/**
 * Card-list rows matching every word of `query` (name, number, Bandai's
 * caption, and for full cards category, trait and effect; case-insensitive)
 * and, if given, a color. Reveal-only rows have no color, so a color filter
 * leaves them out. Keeps the list's order.
 */
export function filterCardList(entries: SpoilerEntry[], query: string, color: string | null = null): SpoilerEntry[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  return entries.filter((e) => {
    if (color && !e.card?.colors.includes(color)) return false;
    if (words.length === 0) return true;
    const c = e.card;
    const haystack = [e.name, e.id, e.reveal?.caption ?? '', ...(c ? [c.category, ...c.traits, c.effect ?? '', c.trigger ?? ''] : [])]
      .join(' ')
      .toLowerCase();
    return words.every((w) => haystack.includes(w));
  });
}

/**
 * The colors to offer as card-list filters. A starter deck only holds cards
 * in its Leader's colors, so once its Leader is revealed only those are
 * offered; every other set offers all six. In the usual color order.
 */
export function filterColors(set: SpoilerSet): string[] {
  if (!/starter/i.test(set.kind)) return [...COLORS];
  const leaderColors = new Set(set.cards.filter((c) => c.category === 'Leader').flatMap((c) => c.colors));
  return leaderColors.size === 0 ? [...COLORS] : COLORS.filter((c) => leaderColors.has(c));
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
