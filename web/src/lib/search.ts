// Mirrored by OnePieceTCG/OnePieceTCG/Catalog/CardSearch.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/CardSearch.kt.
import type { Card } from './types';

export interface CardFilters {
  query: string;
  /** Set codes to show; empty means all. */
  sets: string[];
  /** Colours to show (a multi-colour card matches any of them); empty means all. */
  colors: string[];
  /** Categories (Leader, Character…) to show; empty means all. */
  categories: string[];
  /** Rarities to show; empty means all. */
  rarities: string[];
  /** Lowest play cost (Leaders: life) to show; null means no lower limit. */
  costMin: number | null;
  /** Highest play cost (Leaders: life) to show; null means no upper limit. */
  costMax: number | null;
  ownedOnly: boolean;
}

export const EMPTY_FILTERS: CardFilters = {
  query: '',
  sets: [],
  colors: [],
  categories: [],
  rarities: [],
  costMin: null,
  costMax: null,
  ownedOnly: false,
};

/** Filters set besides the search text (for the "Filters (n)" badge); each list and the cost range count once. */
export function activeFilterCount(f: CardFilters): number {
  return [f.sets, f.colors, f.categories, f.rarities].filter((v) => v.length > 0).length +
    (f.costMin !== null || f.costMax !== null ? 1 : 0) +
    (f.ownedOnly ? 1 : 0);
}

/** Adds the value if it isn't picked, removes it if it is. */
export function toggleValue(values: readonly string[], value: string): string[] {
  return values.includes(value) ? values.filter((v) => v !== value) : [...values, value];
}

/**
 * Reads a cost / life text field: a whole number from 0 to 99, or null for
 * empty or anything else (negative, decimals, letters), meaning "no limit".
 */
export function parseCostBound(text: string): number | null {
  const t = text.trim();
  return /^\d{1,2}$/.test(t) ? Number(t) : null;
}

/** True when the card's cost (Leaders: life) is in the range; a min above the max is read the other way round. */
export function matchesCost(cost: number | null, min: number | null, max: number | null): boolean {
  if (min === null && max === null) return true;
  if (cost === null) return false;
  const lo = min !== null && max !== null ? Math.min(min, max) : min;
  const hi = min !== null && max !== null ? Math.max(min, max) : max;
  return (lo === null || cost >= lo) && (hi === null || cost <= hi);
}

/** Matches name, card number, traits and effect text (case-insensitive). */
export function matchesQuery(card: Card, query: string): boolean {
  const q = query.trim().toLowerCase();
  if (!q) return true;
  return (
    card.name.toLowerCase().includes(q) ||
    card.id.toLowerCase().includes(q) ||
    card.traits.some((t) => t.toLowerCase().includes(q)) ||
    (card.effect ?? '').toLowerCase().includes(q)
  );
}

export function filterCards(cards: Card[], f: CardFilters, owned?: Map<string, number>): Card[] {
  return cards.filter((card) => {
    if (f.sets.length && !f.sets.includes(card.set)) return false;
    if (f.colors.length && !card.colors.some((c) => f.colors.includes(c))) return false;
    if (f.categories.length && !f.categories.includes(card.category)) return false;
    if (!matchesRarities(card, f.rarities)) return false;
    if (!matchesCost(card.cost ?? card.life, f.costMin, f.costMax)) return false;
    if (f.ownedOnly && !(owned?.get(card.id) ?? 0)) return false;
    return matchesQuery(card, f.query);
  });
}

/** Comma-separated URL list (`color=Red,Green`); a single value (older links) still works. */
const listParam = (params: URLSearchParams, key: string) => (params.get(key) ?? '').split(',').filter(Boolean);

/**
 * Browse filters from the URL: `?set=OP09,OP10&color=Red,Green&type=Leader&rarity=SR,SEC&costMin=3&costMax=5&owned=1`.
 * Older links with one `cost=N` load as exactly N, and `cost=10` (the old "10+") as 10 or more.
 * Web only: the apps keep filters in memory.
 */
export function filtersFromParams(params: URLSearchParams): CardFilters {
  let costMin = parseCostBound(params.get('costMin') ?? '');
  let costMax = parseCostBound(params.get('costMax') ?? '');
  const legacy = parseCostBound(params.get('cost') ?? '');
  if (costMin === null && costMax === null && legacy !== null) {
    costMin = legacy;
    costMax = legacy >= 10 ? null : legacy;
  }
  return {
    query: params.get('q') ?? '',
    sets: listParam(params, 'set'),
    colors: listParam(params, 'color'),
    categories: listParam(params, 'type'),
    rarities: sortRarities(listParam(params, 'rarity')),
    costMin,
    costMax,
    ownedOnly: params.get('owned') === '1',
  };
}

/** The URL form of the filters (see filtersFromParams). */
export function filtersToParams(f: CardFilters): URLSearchParams {
  const p = new URLSearchParams();
  if (f.query) p.set('q', f.query);
  if (f.sets.length) p.set('set', f.sets.join(','));
  if (f.colors.length) p.set('color', f.colors.join(','));
  if (f.categories.length) p.set('type', f.categories.join(','));
  if (f.rarities.length) p.set('rarity', f.rarities.join(','));
  if (f.costMin !== null) p.set('costMin', String(f.costMin));
  if (f.costMax !== null) p.set('costMax', String(f.costMax));
  if (f.ownedOnly) p.set('owned', '1');
  return p;
}

/** True when no rarity is picked, or the card has one of the picked rarities. */
export function matchesRarities(card: Pick<Card, 'rarity'>, rarities: readonly string[]): boolean {
  return rarities.length === 0 || rarities.includes(card.rarity);
}

/** Adds the rarity if it isn't picked, removes it if it is (kept in display order). */
export function toggleRarity(rarities: readonly string[], rarity: string): string[] {
  const next = rarities.includes(rarity) ? rarities.filter((r) => r !== rarity) : [...rarities, rarity];
  return sortRarities(next);
}

/** Sorts rarity codes into display order; unknown codes go last, alphabetically. */
export function sortRarities(rarities: readonly string[]): string[] {
  const rank = (r: string) => {
    const i = RARITY_ORDER.indexOf(r);
    return i < 0 ? RARITY_ORDER.length : i;
  };
  return [...rarities].sort((a, b) => rank(a) - rank(b) || a.localeCompare(b));
}

/** The rarities that occur in these cards, in display order. */
export function raritiesIn(cards: readonly Pick<Card, 'rarity'>[]): string[] {
  return sortRarities([...new Set(cards.map((c) => c.rarity))]);
}

/** Rarities in display order. */
export const RARITY_ORDER = ['L', 'C', 'UC', 'R', 'SR', 'SEC', 'SP CARD', 'TR', 'P'];
export const RARITY_LABELS: Record<string, string> = {
  L: 'Leader',
  C: 'Common',
  UC: 'Uncommon',
  R: 'Rare',
  SR: 'Super Rare',
  SEC: 'Secret Rare',
  'SP CARD': 'Special',
  TR: 'Treasure Rare',
  P: 'Promo',
};
