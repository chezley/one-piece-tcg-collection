import { CardImage, Modal } from '../components/ui';
import { priceLines } from '../lib/prices';
import { printingLabel, printingsOf } from '../lib/printings';
import type { Card } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Lowest and 7-day average price of a printing, one per line ("Low $13.25",
 * "7d avg $22.10"); nothing when it has no price.
 */
export function PriceLines({ printing }: { printing: string }) {
  const { prices } = useStore();
  const lines = priceLines(prices, printing);
  if (!lines.length) return null;
  return (
    <span className="prices small muted" title={`${prices.source} prices, updated ${prices.updated}`}>
      {lines.map((l) => <span key={l}>{l}</span>)}
    </span>
  );
}

/**
 * Caption under an art tile: its name (rarity, or the set a reprint is from),
 * the card number (the same for every art of a card) and its prices.
 */
export function PrintingCaption({ card, printing }: { card: Card; printing: string }) {
  return (
    <>
      <span className="small">{printingLabel(printing, card)}</span>
      <span className="faint small">{card.id}</span>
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
