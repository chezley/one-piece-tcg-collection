import { describe, expect, it } from 'vitest';
import { baseIdOf, chosenPrinting, printingLabel, printingsOf, printingTitle, withArt } from './printings';
import {
  artNote,
  buyLines,
  CARDMARKET_WANTS_URL,
  cardmarketLine,
  DEFAULT_MARKETPLACE,
  cardmarketVersion,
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

describe('buyLines', () => {
  const pick = (c: BuyLine['card']) => (c.id === 'OP01-025' ? 'OP01-025_p1' : c.id);
  it('includes the Leader and every card in its chosen art', () => {
    const lines = buyLines(leader, [{ card: zoro, count: 4 }, { card: nami, count: 2 }], pick);
    expect(wantsListText('cardmarket', lines)).toBe('1x Roronoa Zoro OP01-001 (V.1)\n4x Roronoa Zoro OP01-025 (V.2)\n2x Nami OP01-016 (V.1)');
  });
  it('subtracts owned copies and drops complete cards', () => {
    const owned = new Map([['OP01-001', 1], ['OP01-025', 1], ['OP01-016', 5]]);
    const lines = buyLines(leader, [{ card: zoro, count: 4 }, { card: nami, count: 2 }], pick, owned);
    expect(lines.map((l) => [l.card.id, l.quantity])).toEqual([['OP01-025', 3]]);
  });
});
