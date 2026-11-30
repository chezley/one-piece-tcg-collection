import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import { matchesQuery } from '../lib/search';
import type { Card, OwnedCard } from '../lib/types';
import { useStore } from '../state/Store';

type Sort = 'recent' | 'number' | 'name';

export function CollectionPage() {
  const { owned, cardsById, addOwned, setOwnedQuantity } = useStore();
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<Sort>('recent');

  const rows = useMemo(() => {
    const list = owned
      .map((o) => ({ entry: o, card: cardsById.get(o.cardId) }))
      .filter((r): r is { entry: OwnedCard; card: Card } => !!r.card && matchesQuery(r.card, query));
    list.sort((a, b) => {
      if (sort === 'recent') return b.entry.dateAdded.localeCompare(a.entry.dateAdded);
      if (sort === 'name') return a.card.name.localeCompare(b.card.name) || a.card.id.localeCompare(b.card.id);
      return a.card.id.localeCompare(b.card.id) || a.entry.condition.localeCompare(b.entry.condition);
    });
    return list;
  }, [owned, cardsById, query, sort]);

  const copies = owned.reduce((s, o) => s + o.quantity, 0);
  const unique = new Set(owned.map((o) => o.cardId)).size;

  return (
    <div className="page">
      <PageHeader title="Collection" />
      {owned.length === 0 ? (
        <Empty title="Your collection is empty">
          Open any card in <Link to="/">Browse</Link> and add the copies you own.
        </Empty>
      ) : (
        <>
          <p className="muted">
            {unique} unique cards · {copies} copies
          </p>
          <div className="toolbar">
            <input className="search" type="search" placeholder="Search your collection" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search your collection" />
            <label className="select inline">
              <span>Sort</span>
              <select value={sort} onChange={(e) => setSort(e.target.value as Sort)}>
                <option value="recent">Recently added</option>
                <option value="number">Card number</option>
                <option value="name">Name</option>
              </select>
            </label>
          </div>
          <ul className="list">
            {rows.map(({ entry, card }) => (
              <li key={`${card.id}|${entry.condition}`} className="list-row">
                <Link to={`/card/${card.id}`} className="list-main">
                  <CardImage card={card} size="sm" />
                  <span className="list-text">
                    <strong>{card.name}</strong>
                    <span className="muted small">
                      <ColorDots colors={card.colors} /> {card.id} · {card.rarity} · {entry.condition}
                    </span>
                  </span>
                </Link>
                <Stepper
                  label={`${card.name} (${entry.condition})`}
                  value={entry.quantity}
                  onDecrement={() => setOwnedQuantity(card.id, entry.condition, entry.quantity - 1)}
                  onIncrement={() => addOwned(card.id, entry.condition)}
                />
              </li>
            ))}
          </ul>
          {rows.length === 0 && <Empty title="No owned cards match" />}
        </>
      )}
    </div>
  );
}
