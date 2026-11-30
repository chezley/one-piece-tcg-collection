import type { Card } from './types';

export interface CardFilters {
  query: string;
  set: string | null;
  color: string | null;
  category: string | null;
  rarity: string | null;
  cost: number | null;
  ownedOnly: boolean;
}

export const EMPTY_FILTERS: CardFilters = {
  query: '',
  set: null,
  color: null,
  category: null,
  rarity: null,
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
    if (f.rarity && card.rarity !== f.rarity) return false;
    if (f.cost !== null) {
      const cost = card.cost ?? card.life;
      if (f.cost >= 10 ? (cost ?? -1) < 10 : cost !== f.cost) return false;
    }
    if (f.ownedOnly && !(owned?.get(card.id) ?? 0)) return false;
    return matchesQuery(card, f.query);
  });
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
