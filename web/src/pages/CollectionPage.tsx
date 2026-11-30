import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, Chip, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import {
  collectionRows,
  matchesPrintingFilter,
  type CollectionSort,
  type PrintingFilter,
} from '../lib/collection';
import { printingLabel } from '../lib/printings';
import { useStore } from '../state/Store';

export function CollectionPage() {
  const { owned, ownedTotals, cardsById, setOwnedQuantity } = useStore();
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<CollectionSort>('recent');
  const [printingFilter, setPrintingFilter] = useState<PrintingFilter>('all');

  const rows = useMemo(
    () => collectionRows(owned, cardsById, query, sort, printingFilter),
    [owned, cardsById, query, sort, printingFilter],
  );
  const altCopies = owned.filter((o) => matchesPrintingFilter(o, 'alternate')).reduce((s, o) => s + o.quantity, 0);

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
            {unique} unique cards · {copies} copies{altCopies > 0 && <> · {altCopies} alternate art</>}
          </p>
          <div className="toolbar">
            <input className="search" type="search" placeholder="Search your collection" value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search your collection" />
            <label className="select inline">
              <span>Sort</span>
              <select value={sort} onChange={(e) => setSort(e.target.value as CollectionSort)}>
                <option value="recent">Recently added</option>
                <option value="number">Card number</option>
                <option value="name">Name</option>
              </select>
            </label>
          </div>
          <div className="chips" role="group" aria-label="Show printings">
            {(
              [
                ['all', 'All printings'],
                ['standard', 'Standard'],
                ['alternate', 'Alternate art'],
              ] as const
            ).map(([value, label]) => (
              <Chip key={value} active={printingFilter === value} onClick={() => setPrintingFilter(value)}>
                {label}
              </Chip>
            ))}
          </div>
          <ul className="list">
            {rows.map(({ card, printing, quantity }) => {
              const alternate = printing !== card.id;
              // The card's copies across all its printings, shown as "(3)" in the stepper.
              const total = ownedTotals.get(card.id) ?? quantity;
              return (
                <li key={`${card.id}|${printing}`} className="list-row">
                  <Link to={`/card/${card.id}`} state={{ printing }} className="list-main">
                    <CardImage card={card} size="sm" printing={printing} />
                    <span className="list-text">
                      <strong>{card.name}</strong>
                      <span className="muted small">
                        <ColorDots colors={card.colors} /> {printing} · {card.rarity}
                        {alternate && <> · {printingLabel(printing)}</>}
                      </span>
                    </span>
                  </Link>
                  <Stepper
                    label={alternate ? `${card.name} (${printingLabel(printing)})` : card.name}
                    value={quantity}
                    // Only when the card is owned in other printings too: otherwise it would repeat the value.
                    total={total !== quantity ? total : undefined}
                    onDecrement={() => setOwnedQuantity(card.id, quantity - 1, printing)}
                    onIncrement={() => setOwnedQuantity(card.id, quantity + 1, printing)}
                  />
                </li>
              );
            })}
          </ul>
          {rows.length === 0 && <Empty title="No owned cards match" />}
        </>
      )}
    </div>
  );
}
