import { artSplit } from '../lib/printings';
import { buyLines, MARKETPLACES, quickBuyUrl, wantsListText } from '../lib/quickBuy';
import type { Card, Deck } from '../lib/types';
import { useStore } from '../state/Store';

/**
 * Quick buy: opens the marketplace chosen in Settings straight away with the
 * deck as a wants list, asking for the art(s) the player chose for each card.
 * TCGplayer gets the list in the URL; for Cardmarket it goes on the clipboard.
 * Returns a function that does it and resolves to a message for the player.
 */
export function useQuickBuy() {
  const { marketplace, quickBuyOnlyMissing, ownedByPrinting, prices } = useStore();
  return async (deck: Deck, leader: Card | null, deckLines: Array<{ card: Card; count: number }>): Promise<string> => {
    const lines = buyLines(leader, deckLines, (c, n) => artSplit(deck, c, n), quickBuyOnlyMissing ? ownedByPrinting : undefined);
    if (!lines.length) return quickBuyOnlyMissing ? 'You already own every card in this deck.' : 'This deck has no cards yet.';
    const name = MARKETPLACES[marketplace].name;
    // Open the tab before awaiting the clipboard so popup blockers allow it.
    window.open(quickBuyUrl(marketplace, lines), '_blank', 'noopener');
    if (marketplace === 'tcgplayer') {
      return `${name} Mass Entry opened with your list. Check the matches, then add them to your cart.`;
    }
    const copied = await (navigator.clipboard?.writeText(wantsListText(marketplace, lines, prices.links)).then(
      () => true,
      () => false,
    ) ?? Promise.resolve(false));
    return copied
      ? `${name} opened and your list is copied: create a wants list → "Add deck list" → paste.`
      : `${name} opened, but the list couldn't be copied to the clipboard.`;
  };
}
