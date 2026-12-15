import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, Chip, ColorDots, Empty, PageHeader, RarityChips, Stepper } from '../components/ui';
import { raritiesIn } from '../lib/search';
import { DEFAULT_BINDER_OPTIONS, POCKETS_PER_PAGE, type PocketsPerPage } from '../lib/binder';
import {
  collectionRows,
  matchesPrintingFilter,
  type CollectionSort,
  type PrintingFilter,
} from '../lib/collection';
import { printingLabel } from '../lib/printings';
import { useStore } from '../state/Store';
import { KEYS, load, save } from '../state/storage';
import { BinderView, type BinderPrefs } from './BinderView';

type CollectionView = 'list' | 'binder';

interface ViewPrefs extends BinderPrefs {
  view: CollectionView;
}

/** The saved view and binder settings; anything unreadable falls back to the defaults. */
function loadViewPrefs(): ViewPrefs {
  const saved = load<unknown>(KEYS.binderView, null);
  const v = (typeof saved === 'object' && saved !== null ? saved : {}) as Record<string, unknown>;
  return {
    view: v.view === 'binder' ? 'binder' : 'list',
    set: typeof v.set === 'string' ? v.set : '',
    pockets: POCKETS_PER_PAGE.includes(v.pockets as PocketsPerPage) ? (v.pockets as PocketsPerPage) : DEFAULT_BINDER_OPTIONS.pockets,
    altArts: v.altArts === true,
    ownedOnly: v.ownedOnly === true,
  };
}

export function CollectionPage() {
  const [prefs, setPrefs] = useState<ViewPrefs>(loadViewPrefs);
  useEffect(() => save(KEYS.binderView, prefs), [prefs]);
  const { view, ...binderPrefs } = prefs;
  return (
    <div className="page">
      <PageHeader title="Collection" />
      <div className="chips" role="group" aria-label="Collection view">
        <Chip active={view === 'list'} onClick={() => setPrefs((p) => ({ ...p, view: 'list' }))}>
          List
        </Chip>
        <Chip active={view === 'binder'} onClick={() => setPrefs((p) => ({ ...p, view: 'binder' }))}>
          Binder
        </Chip>
      </div>
      {view === 'binder' ? <BinderView prefs={binderPrefs} onPrefs={(next) => setPrefs({ ...next, view })} /> : <CollectionListView />}
    </div>
  );
}

function CollectionListView() {
  const { owned, ownedTotals, cardsById, setOwnedQuantity } = useStore();
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<CollectionSort>('recent');
  const [printingFilter, setPrintingFilter] = useState<PrintingFilter>('all');
  const [rarities, setRarities] = useState<string[]>([]);

  const rows = useMemo(
    () => collectionRows(owned, cardsById, query, sort, printingFilter, rarities),
    [owned, cardsById, query, sort, printingFilter, rarities],
  );
  // Only the rarities you own a card of.
  const ownedRarities = useMemo(
    () => raritiesIn(owned.flatMap((o) => (o.quantity > 0 ? [cardsById.get(o.cardId)] : [])).filter((c) => c !== undefined)),
    [owned, cardsById],
  );
  const altCopies = owned.filter((o) => matchesPrintingFilter(o, 'alternate')).reduce((s, o) => s + o.quantity, 0);

  const copies = owned.reduce((s, o) => s + o.quantity, 0);
  const unique = new Set(owned.map((o) => o.cardId)).size;

  return (
    <>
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
          <RarityChips options={ownedRarities} selected={rarities} onChange={setRarities} />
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
                        <ColorDots colors={card.colors} /> {printing} · {alternate ? printingLabel(printing, card) : card.rarity}
                      </span>
                    </span>
                  </Link>
                  <Stepper
                    label={alternate ? `${card.name} (${printingLabel(printing, card)})` : card.name}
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
    </>
  );
}
