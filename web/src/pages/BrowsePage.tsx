import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { setCardTrail, useListNav } from '../components/Shortcuts';
import { CardImage, Chip, COLOR_SWATCH, Empty, PageHeader, RarityChips, useIncremental } from '../components/ui';
import { totalsByPrinting } from '../lib/collection';
import { BULK_COPIES } from '../lib/deckRules';
import {
  activeFilterCount,
  EMPTY_FILTERS,
  filterCards,
  filtersFromParams,
  filtersToParams,
  parseCostBound,
  raritiesIn,
  toggleValue,
  type CardFilters,
} from '../lib/search';
import { CATEGORIES, COLORS } from '../lib/types';
import { useStore } from '../state/Store';
import { SpoilersBanner } from './SpoilersPage';
import { CREDITS } from '../lib/legal';
import { Credit } from './LegalPages';

/** Filters live in the URL so a search can be bookmarked or shared. */
function useFilters(): [CardFilters, (change: Partial<CardFilters>) => void] {
  const [params, setParams] = useSearchParams();
  // Memoized on the query string: a fresh object every render would make the
  // filtered results a new array each render, and useIncremental would reset
  // back to the first page every time it tried to load more (stuck at 60).
  const key = params.toString();
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const filters: CardFilters = useMemo(() => filtersFromParams(params), [key]);
  const update = (change: Partial<CardFilters>) => setParams(filtersToParams({ ...filters, ...change }), { replace: true });
  return [filters, update];
}

export function BrowsePage() {
  const { catalog, owned: ownedCards, ownedTotals, addOwnedCopies } = useStore();
  // Standard-art copies: what Browse's -4 / +4 change.
  const byPrinting = useMemo(() => totalsByPrinting(ownedCards), [ownedCards]);
  const [filters, setFilters] = useFilters();
  const [showFilters, setShowFilters] = useState(false);
  const results = useMemo(() => filterCards(catalog.cards, filters, ownedTotals), [catalog.cards, filters, ownedTotals]);
  const { visible, more, sentinel } = useIncremental(results);
  const rarities = useMemo(() => raritiesIn(catalog.cards), [catalog.cards]);
  // Keyboard: j / k / arrows move between cards, Enter opens, + / − add or remove one standard copy.
  const grid = useRef<HTMLDivElement>(null);
  useListNav(grid, (cardId, delta) => addOwnedCopies(cardId, delta));
  useEffect(() => setCardTrail(results.map((c) => c.id)), [results]);
  const activeCount = activeFilterCount(filters);
  const unpickedSets = catalog.sets.filter((s) => !filters.sets.includes(s.code));

  return (
    <div className="page">
      <PageHeader title="Browse" />
      <SpoilersBanner />
      <div className="toolbar sticky">
        <input
          className="search"
          type="search"
          placeholder="Name, number, trait or effect"
          value={filters.query}
          onChange={(e) => setFilters({ query: e.target.value })}
          aria-label="Search cards"
        />
        <button type="button" className="btn filter-toggle" onClick={() => setShowFilters((s) => !s)} aria-expanded={showFilters}>
          Filters{activeCount ? ` (${activeCount})` : ''}
        </button>
      </div>

      <div className={`filters${showFilters ? ' open' : ''}`}>
        <div className="filter-row">
          <label className="select">
            <span>Sets</span>
            <select
              value=""
              onChange={(e) => e.target.value && setFilters({ sets: [...filters.sets, e.target.value] })}
              disabled={unpickedSets.length === 0}
            >
              <option value="">{filters.sets.length ? 'Add another set…' : 'All sets (pick to narrow)'}</option>
              {unpickedSets.map((s) => (
                <option key={s.code} value={s.code}>
                  {s.code} · {s.name}
                </option>
              ))}
            </select>
          </label>
          <fieldset className="cost-range">
            <legend>Cost / life</legend>
            <input
              type="number"
              inputMode="numeric"
              min={0}
              max={99}
              placeholder="Min"
              aria-label="Minimum cost or life"
              value={filters.costMin ?? ''}
              onChange={(e) => setFilters({ costMin: parseCostBound(e.target.value) })}
            />
            <span aria-hidden="true">–</span>
            <input
              type="number"
              inputMode="numeric"
              min={0}
              max={99}
              placeholder="Max"
              aria-label="Maximum cost or life"
              value={filters.costMax ?? ''}
              onChange={(e) => setFilters({ costMax: parseCostBound(e.target.value) })}
            />
          </fieldset>
        </div>
        {filters.sets.length > 0 && (
          <div className="chips" role="group" aria-label="Picked sets">
            {filters.sets.map((code) => (
              <Chip key={code} active onClick={() => setFilters({ sets: toggleValue(filters.sets, code) })}>
                <span aria-label={`Remove set ${code}`}>{code} ×</span>
              </Chip>
            ))}
            <button type="button" className="btn ghost small" onClick={() => setFilters({ sets: [] })}>
              All sets
            </button>
          </div>
        )}
        <RarityChips options={rarities} selected={filters.rarities} onChange={(rarities) => setFilters({ rarities })} />
        <div className="chips">
          {COLORS.map((c) => (
            <Chip key={c} tint={COLOR_SWATCH[c]} active={filters.colors.includes(c)} onClick={() => setFilters({ colors: toggleValue(filters.colors, c) })}>
              {c}
            </Chip>
          ))}
        </div>
        <div className="chips">
          {CATEGORIES.map((c) => (
            <Chip key={c} active={filters.categories.includes(c)} onClick={() => setFilters({ categories: toggleValue(filters.categories, c) })}>
              {c}
            </Chip>
          ))}
          <Chip active={filters.ownedOnly} onClick={() => setFilters({ ownedOnly: !filters.ownedOnly })}>
            Owned only
          </Chip>
          {activeCount > 0 && (
            <button type="button" className="btn ghost small" onClick={() => setFilters({ ...EMPTY_FILTERS, query: filters.query })}>
              Clear filters
            </button>
          )}
        </div>
      </div>

      <p className="muted count">{results.length.toLocaleString()} cards</p>
      {results.length === 0 ? (
        <Empty title="No cards match">Try a different search or clear the filters.</Empty>
      ) : (
        <div className="card-grid" ref={grid}>
          {visible.map((card) => {
            const owned = ownedTotals.get(card.id) ?? 0;
            const standard = byPrinting.get(card.id) ?? 0;
            return (
              <div key={card.id} className="grid-cell" data-nav-item data-card-id={card.id}>
                <Link to={`/card/${card.id}`} className="grid-card">
                  <CardImage card={card} />
                  {owned > 0 && <span className="owned-badge">×{owned}</span>}
                  <span className="grid-name">{card.name}</span>
                  <span className="grid-meta">
                    {card.id} · {card.rarity}
                  </span>
                </Link>
                <div className="bulk-steps" role="group" aria-label={`${card.name} in your collection, ${BULK_COPIES} at a time`}>
                  <button
                    type="button"
                    className="btn ghost small"
                    onClick={() => addOwnedCopies(card.id, -BULK_COPIES)}
                    disabled={standard === 0}
                    aria-label={`Remove ${BULK_COPIES} ${card.name} from your collection`}
                  >
                    −{BULK_COPIES}
                  </button>
                  <button
                    type="button"
                    className="btn ghost small"
                    onClick={() => addOwnedCopies(card.id, BULK_COPIES)}
                    aria-label={`Add ${BULK_COPIES} ${card.name} to your collection`}
                  >
                    +{BULK_COPIES}
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
      {more && <div ref={sentinel} className="sentinel" />}
      <Credit>{CREDITS.catalog}</Credit>
    </div>
  );
}
