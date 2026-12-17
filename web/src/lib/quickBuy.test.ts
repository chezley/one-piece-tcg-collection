import { describe, expect, it } from 'vitest';
import {
  artSplit,
  artSummary,
  baseIdOf,
  canStepArt,
  chosenPrinting,
  printingLabel,
  printingsOf,
  printingTitle,
  steppedArtCopies,
  withArt,
  withoutArtCopies,
} from './printings';
import {
  artNote,
  buyLines,
  CARDMARKET_WANTS_URL,
  cardmarketLine,
  cardmarketProduct,
  DEFAULT_MARKETPLACE,
  cardmarketVersion,
  productUrl,
  quickBuyUrl,
  tcgplayerLine,
  tcgplayerMassEntryUrl,
  wantsListText,
  type BuyLine,
} from './quickBuy';

const zoro = { id: 'OP01-025', name: 'Roronoa Zoro', set: 'OP01', variants: ['OP01-025_r1', 'OP01-025_p2', 'OP01-025_p1'] };
const nami = { id: 'OP01-016', name: 'Nami', set: 'OP01', variants: [] };
const leader = { id: 'OP01-001', name: 'Roronoa Zoro', set: 'OP01', variants: ['OP01-001_p1'] };

describe('printings', () => {
  it('lists the standard art first, then parallels, then reprints', () => {
    expect(printingsOf(zoro)).toEqual(['OP01-025', 'OP01-025_p1', 'OP01-025_p2', 'OP01-025_r1']);
    expect(printingsOf({ id: 'X-1', variants: ['X-1_p10', 'X-1_p2'] })).toEqual(['X-1', 'X-1_p2', 'X-1_p10']);
  });
  it('labels and resolves printings', () => {
    expect(printingLabel('OP01-025')).toBe('Standard');
    expect(printingLabel('OP01-025_p2')).toBe('Parallel 2');
    expect(printingLabel('OP01-025_r1')).toBe('Reprint 1');
    expect(baseIdOf('OP01-025_p2')).toBe('OP01-025');
  });
  it('names alt arts by their rarity, numbering repeats in printing order', () => {
    const shanks = {
      id: 'OP01-120',
      variants: ['OP01-120_p1', 'OP01-120_p2', 'OP01-120_p3', 'OP01-120_p4', 'OP01-120_p5', 'OP01-120_p6', 'OP01-120_p7', 'OP01-120_p8', 'OP01-120_r1', 'OP01-120_r2'],
      variantRarities: {
        'OP01-120_p1': 'SEC', 'OP01-120_p2': 'SP', 'OP01-120_p3': 'UP', 'OP01-120_p4': 'STP',
        'OP01-120_p5': 'UP', 'OP01-120_p6': 'JDG', 'OP01-120_p7': 'TR', 'OP01-120_p8': 'MR', 'OP01-120_r2': 'MR',
      },
    };
    expect(printingLabel('OP01-120', shanks)).toBe('Standard');
    expect(printingLabel('OP01-120_p1', shanks)).toBe('SEC Alt Art');
    expect(printingLabel('OP01-120_p2', shanks)).toBe('SP');
    expect(printingLabel('OP01-120_p3', shanks)).toBe('UP');
    expect(printingLabel('OP01-120_p4', shanks)).toBe('STP');
    expect(printingLabel('OP01-120_p5', shanks)).toBe('UP 2');
    expect(printingLabel('OP01-120_p6', shanks)).toBe('JDG');
    expect(printingLabel('OP01-120_p7', shanks)).toBe('TR');
    expect(printingLabel('OP01-120_p8', shanks)).toBe('Manga Rare');
    expect(printingLabel('OP01-120_r1', shanks)).toBe('Reprint 1');
    expect(printingLabel('OP01-120_r2', shanks)).toBe('Manga Rare 2');
    expect(printingTitle('OP01-120_p8', shanks)).toBe('Manga Rare');
    expect(printingTitle('OP01-120_p2', shanks)).toBe('Special Rare (SP)');
    expect(printingTitle('OP01-120_p5', shanks)).toBe('Unnumbered Promo (UP 2)');
    expect(printingTitle('OP01-120_p1', shanks)).toBe('SEC Alt Art');
    expect(printingTitle('OP01-120', shanks)).toBe('Standard');
    // Older catalogs without rarities fall back to Bandai's numbering.
    expect(printingLabel('OP01-025_p2', zoro)).toBe('Parallel 2');
    expect(printingTitle('OP01-025_p2', zoro)).toBe('Parallel 2');
    expect(artNote({ card: { ...zoro, variantRarities: { 'OP01-025_p2': 'SP' } }, printingId: 'OP01-025_p2', quantity: 1 })).toBe('SP');
  });
  it('names reprints after the product they were reprinted in', () => {
    const hancock = {
      id: 'OP01-078',
      variants: ['OP01-078_p1', 'OP01-078_r1', 'OP01-078_r2', 'OP01-078_r3', 'OP01-078_r4'],
      variantRarities: { 'OP01-078_p1': 'SR', 'OP01-078_r4': 'MR' },
      reprintSets: { 'OP01-078_r1': 'ST-23', 'OP01-078_r2': 'PRB-01', 'OP01-078_r3': 'PRB-01', 'OP01-078_r4': 'PRB-02' },
    };
    expect(printingLabel('OP01-078_r1', hancock)).toBe('ST-23 Reprint');
    expect(printingLabel('OP01-078_r2', hancock)).toBe('PRB-01 Reprint');
    expect(printingLabel('OP01-078_r3', hancock)).toBe('PRB-01 Reprint 2');
    // A rarity wins over the product: manga reprints stay "Manga Rare".
    expect(printingLabel('OP01-078_r4', hancock)).toBe('Manga Rare');
    expect(printingTitle('OP01-078_r2', hancock)).toBe('PRB-01 Reprint');
    // Only reprints are named after a product.
    expect(printingLabel('OP01-078_p1', { ...hancock, variantRarities: {}, reprintSets: { 'OP01-078_p1': 'PRB-01' } })).toBe('Parallel 1');
  });
  it('uses the chosen art only when the card has it', () => {
    expect(chosenPrinting({ art: { 'OP01-025': 'OP01-025_p2' } }, zoro)).toBe('OP01-025_p2');
    expect(chosenPrinting({ art: { 'OP01-025': 'OP01-025_p9' } }, zoro)).toBe('OP01-025');
    expect(chosenPrinting({}, zoro)).toBe('OP01-025');
  });
  it('drops the entry when the standard art is picked', () => {
    expect(withArt(undefined, 'OP01-025', 'OP01-025_p1')).toEqual({ 'OP01-025': 'OP01-025_p1' });
    expect(withArt({ 'OP01-025': 'OP01-025_p1' }, 'OP01-025', 'OP01-025')).toEqual({});
  });
});

describe('mixing arts', () => {
  // 4x Edward Newgate: 2x Standard, 1x TR, 1x SP.
  const newgate = {
    id: 'OP17-040',
    variants: ['OP17-040_p1', 'OP17-040_p2', 'OP17-040_p3'],
    variantRarities: { 'OP17-040_p1': 'SR', 'OP17-040_p2': 'SP', 'OP17-040_p3': 'TR' },
  };
  const mixed = { artCopies: { 'OP17-040_p2': 1, 'OP17-040_p3': 1 } };

  it('splits copies across arts, the main art taking the rest', () => {
    expect(artSplit({}, newgate, 4)).toEqual([{ printing: 'OP17-040', copies: 4 }]);
    expect(artSplit({ art: { 'OP17-040': 'OP17-040_p2' } }, newgate, 4)).toEqual([{ printing: 'OP17-040_p2', copies: 4 }]);
    expect(artSplit(mixed, newgate, 4)).toEqual([
      { printing: 'OP17-040', copies: 2 },
      { printing: 'OP17-040_p2', copies: 1 },
      { printing: 'OP17-040_p3', copies: 1 },
    ]);
    // The main art can be an alt art, and the standard art one of the others.
    expect(artSplit({ art: { 'OP17-040': 'OP17-040_p3' }, artCopies: { 'OP17-040': 1 } }, newgate, 4)).toEqual([
      { printing: 'OP17-040', copies: 1 },
      { printing: 'OP17-040_p3', copies: 3 },
    ]);
    expect(artSplit(mixed, newgate, 0)).toEqual([]);
  });
  it('takes removed copies from the main art first, then the last arts', () => {
    expect(artSplit(mixed, newgate, 2)).toEqual([
      { printing: 'OP17-040_p2', copies: 1 },
      { printing: 'OP17-040_p3', copies: 1 },
    ]);
    expect(artSplit(mixed, newgate, 1)).toEqual([{ printing: 'OP17-040_p2', copies: 1 }]);
  });
  it('ignores arts the card does not have, and the main art listed as another', () => {
    expect(artSplit({ artCopies: { 'OP17-040_p9': 2, 'OP17-040': 3, 'OP01-001_p1': 1 } }, newgate, 4)).toEqual([
      { printing: 'OP17-040', copies: 4 },
    ]);
  });
  it('moves copies between the main art and another art', () => {
    let deck: { art?: Record<string, string>; artCopies?: Record<string, number> } = {};
    deck = { artCopies: steppedArtCopies(deck, newgate, 4, 'OP17-040_p3', 1) };
    deck = { artCopies: steppedArtCopies(deck, newgate, 4, 'OP17-040_p2', 1) };
    expect(deck.artCopies).toEqual(mixed.artCopies);
    expect(artSummary(artSplit(deck, newgate, 4), newgate)).toBe('2× Standard · 1× SP · 1× TR');
    // Back to the main art: the entry goes away.
    expect(steppedArtCopies(deck, newgate, 4, 'OP17-040_p2', -1)).toEqual({ 'OP17-040_p3': 1 });
  });
  it('only steps while there are copies to move', () => {
    const full = { artCopies: { 'OP17-040_p2': 4 } };
    expect(canStepArt(full, newgate, 4, 'OP17-040_p3', 1)).toBe(false);
    expect(steppedArtCopies(full, newgate, 4, 'OP17-040_p3', 1)).toEqual(full.artCopies);
    expect(canStepArt(full, newgate, 4, 'OP17-040_p2', -1)).toBe(true);
    expect(canStepArt(full, newgate, 4, 'OP17-040_p3', -1)).toBe(false);
    // The main art has no stepper of its own.
    expect(canStepArt({}, newgate, 4, 'OP17-040', 1)).toBe(false);
    expect(canStepArt({}, newgate, 4, 'OP17-040_p9', 1)).toBe(false);
  });
  it('rewrites copies dropped by removing cards rather than bringing them back', () => {
    // 2 copies left: the deck plays 2 SP and no TR. Stepping SP down frees a
    // copy for the main art; the TR copies cut earlier don't come back.
    expect(steppedArtCopies({ artCopies: { 'OP17-040_p2': 2, 'OP17-040_p3': 2 } }, newgate, 2, 'OP17-040_p2', -1)).toEqual({
      'OP17-040_p2': 1,
    });
  });
  it('clears one card without touching the others', () => {
    expect(withoutArtCopies({ 'OP17-040_p2': 1, 'OP17-040': 1, 'OP01-025_p1': 2 }, 'OP17-040')).toEqual({ 'OP01-025_p1': 2 });
    expect(withoutArtCopies(undefined, 'OP17-040')).toEqual({});
  });
  it('summarises the arts for the art button', () => {
    expect(artSummary(artSplit({}, newgate, 4), newgate)).toBeNull();
    expect(artSummary(artSplit({ art: { 'OP17-040': 'OP17-040_p3' } }, newgate, 4), newgate)).toBe('TR');
    expect(artSummary([], newgate)).toBeNull();
  });
});

describe('Cardmarket', () => {
  it('maps printings to versions', () => {
    expect(cardmarketVersion('OP01-025')).toBe(1);
    expect(cardmarketVersion('OP01-025_p1')).toBe(2);
    expect(cardmarketVersion('OP01-025_p3')).toBe(4);
    expect(cardmarketVersion('OP01-025_r1')).toBeNull();
  });
  it('writes "Add deck list" lines: card number unbracketed, version in parentheses', () => {
    expect(cardmarketLine({ card: zoro, printingId: 'OP01-025_p1', quantity: 4 })).toBe('4x Roronoa Zoro OP01-025 (V.2)');
    expect(cardmarketLine({ card: nami, printingId: 'OP01-016', quantity: 2 })).toBe('2x Nami OP01-016 (V.1)');
    expect(cardmarketLine({ card: zoro, printingId: 'OP01-025_r1', quantity: 1 })).toBe('1x Roronoa Zoro OP01-025');
  });
  it("reads the expansion and version from the art's product link", () => {
    expect(cardmarketProduct({ cardmarket: 'Legacy-of-the-Master/Sanji-OP12-070-V2' })).toEqual({ expansion: 'Legacy of the Master', version: 2 });
    expect(cardmarketProduct({ cardmarket: 'The-Best/Roronoa-Zoro-OP01-025-V3' })).toEqual({ expansion: 'The Best', version: 3 });
    expect(cardmarketProduct({ cardmarket: 'Romance-Dawn/Roronoa-Zoro-OP01-025' })).toEqual({ expansion: 'Romance Dawn', version: 1 });
    expect(cardmarketProduct({ cardmarket: 'Adventure-on-Kamis-Island/Enel-OP15-118-V3' })).toEqual({ expansion: "Adventure on Kami's Island", version: 3 });
    expect(cardmarketProduct({ cardmarket: 'The-Azure-Seas-Seven/Shanks-OP14-001-V2' })).toEqual({ expansion: "The Azure Sea's Seven", version: 2 });
    expect(cardmarketProduct({ tcgplayer: 1 })).toBeNull();
    expect(cardmarketProduct(undefined)).toBeNull();
  });
  it('names version and expansion when the art has a product link', () => {
    const links = {
      'OP01-025_p1': { cardmarket: 'The-Best/Roronoa-Zoro-OP01-025-V3' },
      'OP01-016': { cardmarket: 'Romance-Dawn/Nami-OP01-016-V1' },
    };
    expect(cardmarketLine({ card: zoro, printingId: 'OP01-025_p1', quantity: 4 }, links)).toBe('4x Roronoa Zoro OP01-025 (V.3) (The Best)');
    expect(cardmarketLine({ card: nami, printingId: 'OP01-016', quantity: 2 }, links)).toBe('2x Nami OP01-016 (V.1) (Romance Dawn)');
    expect(cardmarketLine({ card: zoro, printingId: 'OP01-025_p2', quantity: 1 }, links)).toBe('1x Roronoa Zoro OP01-025 (V.3)');
    expect(wantsListText('cardmarket', [{ card: nami, printingId: 'OP01-016', quantity: 2 }], links)).toBe('2x Nami OP01-016 (V.1) (Romance Dawn)');
  });
});

describe('TCGplayer', () => {
  it('marks parallels and adds the set code', () => {
    expect(tcgplayerLine({ card: zoro, printingId: 'OP01-025_p2', quantity: 4 })).toBe('4 Roronoa Zoro (Parallel) [OP01]');
    expect(tcgplayerLine({ card: nami, printingId: 'OP01-016', quantity: 2 })).toBe('2 Nami [OP01]');
  });
  it('pre-fills Mass Entry from the URL', () => {
    const lines: BuyLine[] = [
      { card: leader, printingId: 'OP01-001_p1', quantity: 1 },
      { card: nami, printingId: 'OP01-016', quantity: 4 },
    ];
    const url = new URL(tcgplayerMassEntryUrl(lines));
    expect(url.origin + url.pathname).toBe('https://www.tcgplayer.com/massentry');
    expect(url.searchParams.get('productline')).toBe('One Piece Card Game');
    expect(url.searchParams.get('c')).toBe('1 Roronoa Zoro (Parallel) [OP01]||4 Nami [OP01]');
    expect(url.search).not.toContain('+');
  });
});

describe('quickBuyUrl', () => {
  it('opens the marketplace chosen in Settings', () => {
    const lines: BuyLine[] = [{ card: nami, printingId: 'OP01-016', quantity: 4 }];
    expect(quickBuyUrl('cardmarket', lines)).toBe(CARDMARKET_WANTS_URL);
    expect(quickBuyUrl('tcgplayer', lines)).toBe(tcgplayerMassEntryUrl(lines));
    expect(DEFAULT_MARKETPLACE).toBe('cardmarket');
  });
});

describe('productUrl', () => {
  const links = {
    'OP15-118_p2': { cardmarket: 'Adventure-on-Kamis-Island/Enel-OP15-118-V3', tcgplayer: 685479 },
    'OP15-118': { cardmarket: 'Adventure-on-Kamis-Island/Enel-OP15-118-V1' },
  };
  it("opens the art's own product page when the price data links it", () => {
    expect(productUrl('cardmarket', 'OP15-118_p2', links)).toBe(
      'https://www.cardmarket.com/en/OnePiece/Products/Singles/Adventure-on-Kamis-Island/Enel-OP15-118-V3',
    );
    expect(productUrl('tcgplayer', 'OP15-118_p2', links)).toBe('https://www.tcgplayer.com/product/685479');
  });
  it('searches for the card number otherwise', () => {
    expect(productUrl('tcgplayer', 'OP15-118', links)).toBe(
      'https://www.tcgplayer.com/search/one-piece-card-game/product?productLineName=one-piece-card-game&q=OP15-118',
    );
    expect(productUrl('cardmarket', 'OP15-118_p1', links)).toBe(
      'https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP15-118',
    );
    expect(productUrl('cardmarket', 'OP01-025_r1')).toBe('https://www.cardmarket.com/en/OnePiece/Products/Search?searchString=OP01-025');
  });
});

describe('buyLines', () => {
  const pick = (c: BuyLine['card'], n: number) => artSplit({ art: { 'OP01-025': 'OP01-025_p1' } }, c, n);
  it('includes the Leader and every card in its chosen art', () => {
    const lines = buyLines(leader, [{ card: zoro, count: 4 }, { card: nami, count: 2 }], pick);
    expect(wantsListText('cardmarket', lines)).toBe('1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)');
  });
  it('subtracts owned copies and drops complete cards', () => {
    const owned = new Map([['OP01-001', 1], ['OP01-025', 1], ['OP01-016', 5]]);
    const lines = buyLines(leader, [{ card: zoro, count: 4 }, { card: nami, count: 2 }], pick, owned);
    expect(lines.map((l) => [l.card.id, l.quantity])).toEqual([['OP01-025', 3]]);
  });
  it('buys each art of a card mixing arts', () => {
    const deck = { artCopies: { 'OP01-025_p1': 1, 'OP01-025_r1': 1 } };
    const lines = buyLines(null, [{ card: zoro, count: 4 }], (c, n) => artSplit(deck, c, n));
    expect(wantsListText('cardmarket', lines)).toBe('2x Roronoa Zoro OP01-025 (V.1)\n1x Roronoa Zoro OP01-025 (V.2)\n1x Roronoa Zoro OP01-025');
  });
  it('counts owned copies of the same art first, then any other art', () => {
    const deck = { artCopies: { 'OP01-025_p1': 1, 'OP01-025_p2': 1 } };
    const split = (c: BuyLine['card'], n: number) => artSplit(deck, c, n);
    const need = (owned: Array<[string, number]>) =>
      buyLines(null, [{ card: zoro, count: 4 }], split, new Map(owned)).map((l) => [l.printingId, l.quantity]);
    // Owning the alt art: only the standard copies are left to buy.
    expect(need([['OP01-025_p1', 1]])).toEqual([['OP01-025', 2], ['OP01-025_p2', 1]]);
    // Owning 3 standard copies: 2 are played, the 3rd covers the first other art.
    expect(need([['OP01-025', 3]])).toEqual([['OP01-025_p2', 1]]);
    // An art the deck doesn't play still counts, from the first line on.
    expect(need([['OP01-025_r1', 1]])).toEqual([['OP01-025', 1], ['OP01-025_p1', 1], ['OP01-025_p2', 1]]);
    expect(need([['OP01-025_r1', 9]])).toEqual([]);
    // Another card's copies don't count.
    expect(need([['OP01-016', 4]])).toEqual([['OP01-025', 2], ['OP01-025_p1', 1], ['OP01-025_p2', 1]]);
  });
});
