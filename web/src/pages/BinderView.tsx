import { useEffect, useMemo, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { CardImage, Chip, Modal } from '../components/ui';
import {
  POCKETS_PER_PAGE,
  binderCards,
  binderColumns,
  binderPages,
  binderPockets,
  binderProgress,
  clampPage,
  defaultBinderSet,
  type BinderOptions,
  type BinderPocket,
  type PocketsPerPage,
} from '../lib/binder';
import { printingLabel } from '../lib/printings';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';
import { PrintingCaption } from './ArtPicker';

/** Binder settings remembered between visits (not part of the backup). */
export interface BinderPrefs extends BinderOptions {
  /** Set code; empty = the default set (see `defaultBinderSet`). */
  set: string;
}

/**
 * Collection → Binder: one set's cards in pages of 9, 12 or 16 pockets,
 * in card-number order, with an empty outline for each missing card. Swipe,
 * use the arrows (or the arrow keys) to turn pages. Tap a pocket to open the
 * card; "Art" picks which owned art fills it. Same as the iOS app's
 * `BinderView` and Android's `BinderScreen`; logic in lib/binder.ts.
 */
export function BinderView({ prefs, onPrefs }: { prefs: BinderPrefs; onPrefs: (prefs: BinderPrefs) => void }) {
  const { catalog, cardsById, ownedTotals, ownedByPrinting, binderArt, setBinderArt } = useStore();
  const set = catalog.sets.some((s) => s.code === prefs.set) ? prefs.set : defaultBinderSet(catalog.sets, catalog.cards, ownedTotals);
  const cards = useMemo(() => binderCards(catalog.cards, set), [catalog.cards, set]);
  const pockets = useMemo(
    () => binderPockets(cards, ownedByPrinting, binderArt, prefs),
    [cards, ownedByPrinting, binderArt, prefs],
  );
  const pages = useMemo(() => binderPages(pockets, prefs.pockets), [pockets, prefs.pockets]);
  const [pageIndex, setPageIndex] = useState(0);
  const page = clampPage(pageIndex, pages.length);
  const [picking, setPicking] = useState<BinderPocket | null>(null);
  const progress = binderProgress(pockets);

  // A new set or layout starts on the first page.
  useEffect(() => setPageIndex(0), [set, prefs.pockets, prefs.altArts, prefs.ownedOnly]);

  const go = (delta: number) => setPageIndex(clampPage(page + delta, pages.length));

  // Arrow keys turn pages, unless the user is typing or choosing in a field.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (picking || (e.target instanceof HTMLElement && e.target.closest('input, select, textarea'))) return;
      if (e.key === 'ArrowLeft') setPageIndex((p) => clampPage(p - 1, pages.length));
      if (e.key === 'ArrowRight') setPageIndex((p) => clampPage(p + 1, pages.length));
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [pages.length, picking]);

  // Swipe left / right on the page.
  const touchStart = useRef<{ x: number; y: number } | null>(null);
  const onTouchStart = (e: React.TouchEvent) => {
    const t = e.touches[0];
    touchStart.current = { x: t.clientX, y: t.clientY };
  };
  const onTouchEnd = (e: React.TouchEvent) => {
    const start = touchStart.current;
    touchStart.current = null;
    if (!start) return;
    const t = e.changedTouches[0];
    const dx = t.clientX - start.x;
    if (Math.abs(dx) > 50 && Math.abs(dx) > Math.abs(t.clientY - start.y) * 1.5) go(dx < 0 ? 1 : -1);
  };

  const update = (change: Partial<BinderPrefs>) => onPrefs({ ...prefs, set, ...change });
  const columns = binderColumns(prefs.pockets);
  const pickingCard = picking ? cardsById.get(picking.cardId) : undefined;

  return (
    <>
      <div className="toolbar binder-toolbar">
        <label className="select inline">
          <span>Set</span>
          <select value={set} onChange={(e) => update({ set: e.target.value })}>
            {catalog.sets.map((s) => (
              <option key={s.code} value={s.code}>
                {s.code} · {s.name}
              </option>
            ))}
          </select>
        </label>
        <label className="select inline">
          <span>Pockets</span>
          <select value={prefs.pockets} onChange={(e) => update({ pockets: Number(e.target.value) as PocketsPerPage })}>
            {POCKETS_PER_PAGE.map((n) => (
              <option key={n} value={n}>
                {n} per page
              </option>
            ))}
          </select>
        </label>
      </div>
      <div className="chips" role="group" aria-label="Binder options">
        <Chip active={prefs.altArts} onClick={() => update({ altArts: !prefs.altArts })}>
          Alt arts in own pockets
        </Chip>
        <Chip active={prefs.ownedOnly} onClick={() => update({ ownedOnly: !prefs.ownedOnly })}>
          Owned only
        </Chip>
      </div>
      <p className="muted small">
        {progress.filled} of {progress.total} {prefs.altArts ? 'arts' : 'cards'} collected
      </p>
      <nav className="binder-nav" aria-label="Binder pages">
        <button type="button" className="btn small" onClick={() => go(-1)} disabled={page === 0} aria-label="Previous page">
          ‹
        </button>
        <span aria-live="polite">
          Page {page + 1} of {pages.length}
        </span>
        <button type="button" className="btn small" onClick={() => go(1)} disabled={page >= pages.length - 1} aria-label="Next page">
          ›
        </button>
      </nav>
      <div
        className="binder-page"
        style={{ gridTemplateColumns: `repeat(${columns}, minmax(0, 1fr))` }}
        onTouchStart={onTouchStart}
        onTouchEnd={onTouchEnd}
      >
        {Array.from({ length: prefs.pockets }, (_, i) => {
          const pocket = pages[page][i];
          const card = pocket ? cardsById.get(pocket.cardId) : undefined;
          if (!pocket || !card) return <div key={`blank-${i}`} className="binder-pocket blank" aria-hidden="true" />;
          return <Pocket key={`${pocket.printing}`} pocket={pocket} card={card} onPickArt={() => setPicking(pocket)} />;
        })}
      </div>
      {pockets.length === 0 && <p className="muted small">{prefs.ownedOnly ? 'You don’t own any cards from this set yet.' : 'This set has no cards.'}</p>}
      {picking && pickingCard && (
        <Modal title={`Binder art · ${pickingCard.name}`} onClose={() => setPicking(null)}>
          <p className="muted small">Pick which of your arts fills this pocket.</p>
          <div className="art-grid" role="radiogroup" aria-label={`Binder art for ${pickingCard.name}`}>
            {picking.choices.map((printing) => (
              <button
                key={printing}
                type="button"
                role="radio"
                aria-checked={printing === picking.printing}
                className={`art-option${printing === picking.printing ? ' selected' : ''}`}
                onClick={() => {
                  setBinderArt(pickingCard.id, printing);
                  setPicking(null);
                }}
              >
                <CardImage card={pickingCard} printing={printing} size="md" />
                <PrintingCaption card={pickingCard} printing={printing} />
              </button>
            ))}
          </div>
        </Modal>
      )}
    </>
  );
}

function Pocket({ pocket, card, onPickArt }: { pocket: BinderPocket; card: Card; onPickArt: () => void }) {
  const missing = pocket.owned === 0;
  const alternate = pocket.printing !== card.id;
  const name = alternate ? `${card.name} (${printingLabel(pocket.printing, card)})` : card.name;
  return (
    <div className={`binder-pocket${missing ? ' missing' : ''}`}>
      <Link
        to={`/card/${card.id}`}
        state={{ printing: pocket.printing }}
        className="binder-card"
        aria-label={`${pocket.printing} ${name}${missing ? ', missing' : `, ${pocket.owned} owned`}`}
      >
        {missing ? (
          <span className="binder-empty">
            <span className="binder-number">{card.id}</span>
            <span className="binder-name">{card.name}</span>
            {alternate && <span className="binder-name">{printingLabel(pocket.printing, card)}</span>}
          </span>
        ) : (
          <>
            <CardImage card={card} printing={pocket.printing} size="md" />
            {pocket.owned > 1 && <span className="owned-badge">×{pocket.owned}</span>}
          </>
        )}
      </Link>
      {pocket.choices.length > 1 && (
        <button type="button" className="binder-art-btn" onClick={onPickArt} aria-label={`Choose the art for ${card.name}`}>
          Art · {pocket.choices.length}
        </button>
      )}
    </div>
  );
}
