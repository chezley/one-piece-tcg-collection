// Mirrored by OnePieceTCG/OnePieceTCG/Catalog/CardSearch.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/CardSearch.kt.
import type { Card } from './types';

export interface CardFilters {
  query: string;
  set: string | null;
  color: string | null;
  category: string | null;
  /** Rarities to show; empty means all. */
  rarities: string[];
  cost: number | null;
  ownedOnly: boolean;
}

export const EMPTY_FILTERS: CardFilters = {
  query: '',
  set: null,
  color: null,
  category: null,
  rarities: [],
  cost: null,
  ownedOnly: false,
};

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
    if (f.set && card.set !== f.set) return false;
    if (f.color && !card.colors.includes(f.color)) return false;
    if (f.category && card.category !== f.category) return false;
    if (!matchesRarities(card, f.rarities)) return false;
    if (f.cost !== null) {
      const cost = card.cost ?? card.life;
      if (f.cost >= 10 ? (cost ?? -1) < 10 : cost !== f.cost) return false;
    }
    if (f.ownedOnly && !(owned?.get(card.id) ?? 0)) return false;
    return matchesQuery(card, f.query);
  });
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
