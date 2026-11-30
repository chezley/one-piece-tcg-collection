import { useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, Chip, ColorDots, Empty, PageHeader, Stepper } from '../components/ui';
import {
  collectionRows,
  entryLabel,
  matchesPrintingFilter,
  printingOfEntry,
  printingSplits,
  splitSummary,
  type CollectionSort,
  type PrintingFilter,
} from '../lib/collection';
import { useStore } from '../state/Store';

export function CollectionPage() {
  const { owned, cardsById, addOwned, setOwnedQuantity } = useStore();
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<CollectionSort>('recent');
  const [printingFilter, setPrintingFilter] = useState<PrintingFilter>('all');

  const rows = useMemo(
    () => collectionRows(owned, cardsById, query, sort, printingFilter),
    [owned, cardsById, query, sort, printingFilter],
  );
  // Per-card totals across printings, shown on rows of cards owned in more than one art.
  const splits = useMemo(() => printingSplits(owned), [owned]);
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
            {rows.map(({ entry, card }) => {
              const printing = printingOfEntry(entry);
              const label = entryLabel(entry);
              const split = splits.get(card.id);
              return (
                <li key={`${card.id}|${printing}|${entry.condition}`} className="list-row">
                  <Link to={`/card/${card.id}`} state={{ printing }} className="list-main">
                    <CardImage card={card} size="sm" printing={printing} />
                    <span className="list-text">
                      <strong>{card.name}</strong>
                      <span className="muted small">
                        <ColorDots colors={card.colors} /> {printing} · {card.rarity} · {label}
                      </span>
                      {split && split.printings > 1 && <span className="small split-total">{splitSummary(split)}</span>}
                    </span>
                  </Link>
                  <Stepper
                    label={`${card.name} (${label})`}
                    value={entry.quantity}
                    onDecrement={() => setOwnedQuantity(card.id, entry.condition, entry.quantity - 1, printing)}
                    onIncrement={() => addOwned(card.id, entry.condition, 1, printing)}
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
