import { describe, expect, it } from 'vitest';
import { baseIdOf, chosenPrinting, printingLabel, printingsOf, withArt } from './printings';
import { buyLines, cardmarketLine, cardmarketVersion, tcgplayerLine, tcgplayerMassEntryUrl, wantsListText, type BuyLine } from './quickBuy';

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
