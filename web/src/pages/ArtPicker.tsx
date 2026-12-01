import { CardImage, Modal } from '../components/ui';
import { priceLines } from '../lib/prices';
import { printingLabel, printingsOf } from '../lib/printings';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Price and 7-day average of a printing on the marketplace picked in
 * Settings, one per line ("Price €10.82", "7d avg €10.85"); nothing when it
 * has no price.
 */
export function PriceLines({ printing }: { printing: string }) {
  const { prices, marketplace } = useStore();
  const lines = priceLines(prices, printing, marketplace);
  if (!lines.length) return null;
  return (
    <span className="prices small muted" title={`Prices updated ${prices.updated}. Pick the marketplace in Settings.`}>
      {lines.map((l) => <span key={l}>{l}</span>)}
    </span>
  );
}

/**
 * Caption under an art tile: its name (rarity, or the set a reprint is from)
 * and its prices. No card number: it is the same for every art of a card.
 */
export function PrintingCaption({ card, printing }: { card: Card; printing: string }) {
  return (
    <>
      <span className="small">{printingLabel(printing, card)}</span>
      <PriceLines printing={printing} />
    </>
  );
}

/** Lets the player pick which printing (standard or alternate art) of a card their deck uses. */
export function ArtPicker({
  card,
  selected,
  onPick,
  onClose,
}: {
  card: Card;
  selected: string;
  onPick: (printingId: string) => void;
  onClose: () => void;
}) {
  return (
    <Modal title={`Art · ${card.name}`} onClose={onClose}>
      <p className="muted small">Quick buy asks the marketplace for the art you pick here.</p>
      <div className="art-grid" role="radiogroup" aria-label={`Art for ${card.name}`}>
        {printingsOf(card).map((printing) => (
          <button
            key={printing}
            type="button"
            role="radio"
            aria-checked={printing === selected}
            className={`art-option${printing === selected ? ' selected' : ''}`}
            onClick={() => onPick(printing)}
          >
            <CardImage card={card} printing={printing} size="md" />
            <PrintingCaption card={card} printing={printing} />
          </button>
        ))}
      </div>
    </Modal>
  );
}
