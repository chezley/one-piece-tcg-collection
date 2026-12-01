import { CardImage, Modal, Stepper } from '../components/ui';
import { priceLines } from '../lib/prices';
import { artSplit, artSummary, canStepArt, chosenPrinting, printingLabel, printingsOf } from '../lib/printings';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Minimum price of a printing on the marketplace picked in Settings
 * ("Price €10.82", or "Low $13.25" plus "TCGplayer" as a fallback); nothing
 * when it has no price.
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

/**
 * Lets the player pick which printing (standard or alternate art) of a card
 * their deck uses. Tapping an art plays every copy in it. With more than one
 * copy, the other arts get − / + steppers that move copies to and from that
 * main art, to mix arts ("2× Standard, 1× TR, 1× SP"). Same as the iOS app's
 * `ArtPickerView`.
 */
export function ArtPicker({
  card,
  deck,
  count,
  onPick,
  onStep,
  onClose,
}: {
  card: Card;
  /** The deck's art choices. */
  deck: Pick<Deck, 'art' | 'artCopies'>;
  /** Copies the deck plays (1 for the Leader). */
  count: number;
  /** Plays every copy in `printingId`. */
  onPick: (printingId: string) => void;
  /** Moves one copy from the main art to `printingId` (1) or back (-1). */
  onStep: (printingId: string, delta: 1 | -1) => void;
  onClose: () => void;
}) {
  const main = chosenPrinting(deck, card);
  const split = artSplit(deck, card, count);
  const copiesOf = (p: string) => split.find((s) => s.printing === p)?.copies ?? 0;
  const mixing = count > 1;
  const mainLabel = printingLabel(main, card);
  return (
    <Modal title={`Art · ${card.name}`} onClose={onClose}>
      <p className="muted small">
        {mixing
          ? `Tap an art to play all ${count} copies in it, or use − and + to mix arts. Copies you add come from the ${mainLabel} art.`
          : 'Quick buy asks the marketplace for the art you pick here.'}
      </p>
      {mixing && <p className="small split-summary">{artSummary(split, card) ?? `${count}× Standard`}</p>}
      <div className="art-grid" role={mixing ? 'group' : 'radiogroup'} aria-label={`Art for ${card.name}`}>
        {printingsOf(card).map((printing) => {
          const copies = copiesOf(printing);
          const selected = mixing ? copies > 0 : printing === main;
          const label = printingLabel(printing, card);
          const tile = (
            <button
              key={printing}
              type="button"
              role={mixing ? undefined : 'radio'}
              aria-checked={mixing ? undefined : selected}
              aria-label={mixing ? `Play all ${count} copies as ${label}` : undefined}
              className={`art-option${selected ? ' selected' : ''}`}
              onClick={() => onPick(printing)}
            >
              <CardImage card={card} printing={printing} size="md" />
              <PrintingCaption card={card} printing={printing} />
            </button>
          );
          if (!mixing) return tile;
          return (
            <div key={printing} className="art-tile">
              {tile}
              {printing === main ? (
                <span className="art-main small" aria-label={`${copies} ${label}, the main art`}>
                  {copies}× · main art
                </span>
              ) : (
                <Stepper
                  label={label}
                  value={copies}
                  canIncrement={canStepArt(deck, card, count, printing, 1)}
                  canDecrement={canStepArt(deck, card, count, printing, -1)}
                  onIncrement={() => onStep(printing, 1)}
                  onDecrement={() => onStep(printing, -1)}
                />
              )}
            </div>
          );
        })}
      </div>
    </Modal>
  );
}
