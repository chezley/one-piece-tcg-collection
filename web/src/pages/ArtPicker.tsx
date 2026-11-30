import { CardImage, Modal } from '../components/ui';
import { printingLabel, printingsOf } from '../lib/printings';
import type { Card } from '../lib/types';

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
            <span className="small">{printingLabel(printing, card)}</span>
            <span className="faint small">{printing}</span>
          </button>
        ))}
      </div>
    </Modal>
  );
}
