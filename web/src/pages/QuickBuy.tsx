import { useState } from 'react';
import { Modal } from '../components/ui';
import { chosenPrinting } from '../lib/printings';
import {
  artNote,
  buyLines,
  CARDMARKET_WANTS_URL,
  MARKETPLACES,
  tcgplayerMassEntryUrl,
  wantsListText,
  type Marketplace,
} from '../lib/quickBuy';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Sends a deck to Cardmarket or TCGplayer as a wants list, asking for the art
 * the player chose for each card in the deck builder.
 */
export function QuickBuy({
  deck,
  leader,
  lines: deckLines,
  onClose,
}: {
  deck: Deck;
  leader: Card | null;
  lines: Array<{ card: Card; count: number }>;
  onClose: () => void;
}) {
  const { marketplace, setMarketplace, ownedTotals } = useStore();
  const [market, setMarket] = useState<Marketplace | null>(marketplace);
  const [onlyMissing, setOnlyMissing] = useState(false);
  const [status, setStatus] = useState<string | null>(null);

  const lines = buyLines(leader, deckLines, (c) => chosenPrinting(deck, c), onlyMissing ? ownedTotals : undefined);
  const copies = lines.reduce((n, l) => n + l.quantity, 0);
  const text = market ? wantsListText(market, lines) : '';

  const choose = (m: Marketplace) => {
    setMarket(m);
    setMarketplace(m);
    setStatus(null);
  };

  const copy = () =>
    navigator.clipboard?.writeText(text).then(
      () => true,
      () => false,
    ) ?? Promise.resolve(false);

  const go = async () => {
    if (!market || !lines.length) return;
    if (market === 'tcgplayer') {
      window.open(tcgplayerMassEntryUrl(lines), '_blank', 'noopener');
      setStatus('TCGplayer Mass Entry opened with your list. Check the matches, then add them to your cart or save them to a list.');
      return;
    }
    // Open the tab before awaiting the clipboard so popup blockers allow it.
    window.open(CARDMARKET_WANTS_URL, '_blank', 'noopener');
    const copied = await copy();
    setStatus(
      copied
        ? 'List copied. On Cardmarket: create a wants list → "Add deck list" → paste.'
        : 'Copy the list below, then on Cardmarket: create a wants list → "Add deck list" → paste.',
    );
  };

  return (
    <Modal title="Quick buy" onClose={onClose}>
      <p className="muted small">Pick where to buy. We build a wants list with the art you chose for each card.</p>
      <div className="market-choice" role="radiogroup" aria-label="Marketplace">
        {(Object.keys(MARKETPLACES) as Marketplace[]).map((m) => (
          <button
            key={m}
            type="button"
            role="radio"
            aria-checked={market === m}
            className={`market-option${market === m ? ' selected' : ''}`}
            onClick={() => choose(m)}
          >
            <strong>{MARKETPLACES[m].name}</strong>
            <span className="muted small">{MARKETPLACES[m].region}</span>
          </button>
        ))}
      </div>

      <label className="toggle">
        <input type="checkbox" checked={onlyMissing} onChange={(e) => setOnlyMissing(e.target.checked)} />
        Only cards I don't own yet
      </label>

      {lines.length === 0 ? (
        <p className="muted">{onlyMissing ? 'You already own every card in this deck.' : 'This deck has no cards yet.'}</p>
      ) : (
        <>
          <p className="muted small">
            {copies} cards · {lines.length} lines · {lines.filter((l) => artNote(l)).length} alternate arts
          </p>
          <ul className="buy-lines">
            {lines.map((l) => (
              <li key={l.card.id}>
                <span>{l.quantity}×</span> {l.card.name} <span className="faint">{l.card.id}</span>
                {artNote(l) && <span className="badge mid">{artNote(l)}</span>}
              </li>
            ))}
          </ul>
        </>
      )}

      {market && lines.length > 0 && (
        <>
          <div className="button-row">
            <button type="button" className="btn primary" onClick={go}>
              {market === 'cardmarket' ? 'Copy list & open Cardmarket Wants' : 'Open in TCGplayer Mass Entry'}
            </button>
            <button
              type="button"
              className="btn"
              onClick={() => copy().then((ok) => setStatus(ok ? 'List copied.' : "Couldn't copy — select the text below.")) }
            >
              Copy list
            </button>
          </div>
          {status && <p className="notice" role="status">{status}</p>}
          <details className="buy-text">
            <summary className="small muted">{MARKETPLACES[market].name} list text</summary>
            <textarea readOnly value={text} rows={Math.min(12, lines.length + 1)} aria-label="Wants list text" onFocus={(e) => e.currentTarget.select()} />
          </details>
          <p className="faint small">
            {market === 'cardmarket'
              ? 'Versions: V.1 is the standard art, V.2 onwards the parallels in release order. Reprints are requested as any version.'
              : 'Alternate arts are requested as "(Parallel)". Mass Entry shows any line it couldn’t match so you can fix it there.'}
          </p>
        </>
      )}
    </Modal>
  );
}
