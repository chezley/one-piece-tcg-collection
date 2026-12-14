// Mirrored as OnePieceTCGTests/DeckImageTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/DeckImageTest.kt — keep the cases in step.
import { describe, expect, it } from 'vitest';
import {
  badgeText,
  cardHeight,
  cardWidth,
  deckImageCaption,
  deckImageFileName,
  deckGridOrder,
  deckImageFrame,
  deckImageTiles,
  fitGrid,
  stripeSegments,
} from './deckImage';

const card = (id: string, category: string, cost: number | null, variants: string[] = []) => ({ id, category, cost, variants });

describe('deckImageTiles', () => {
  const lines = [
    { card: card('OP01-026', 'Event', 2), count: 2 },
    { card: card('OP01-025', 'Character', 3, ['OP01-025_r1', 'OP01-025_p2', 'OP01-025_p1']), count: 4 },
    { card: card('OP02-001', 'Character', null), count: 1 },
    { card: card('OP01-016', 'Character', 1), count: 4 },
    { card: card('OP01-030', 'Stage', 1), count: 1 },
    { card: card('OP01-013', 'Character', 1), count: 2 },
    { card: card('OP01-099', 'Character', 1), count: 0 },
  ];

  it('sorts Characters, Events, Stages by cost then number, one tile per art', () => {
    const deck = { art: { 'OP01-025': 'OP01-025_p1' }, artCopies: { 'OP01-025': 1 } };
    expect(deckImageTiles(deck, lines)).toEqual([
      { cardId: 'OP01-013', printing: 'OP01-013', copies: 2 },
      { cardId: 'OP01-016', printing: 'OP01-016', copies: 4 },
      { cardId: 'OP01-025', printing: 'OP01-025', copies: 1 },
      { cardId: 'OP01-025', printing: 'OP01-025_p1', copies: 3 },
      { cardId: 'OP02-001', printing: 'OP02-001', copies: 1 },
      { cardId: 'OP01-026', printing: 'OP01-026', copies: 2 },
      { cardId: 'OP01-030', printing: 'OP01-030', copies: 1 },
    ]);
  });

  it('uses the standard art when no art was picked', () => {
    expect(deckImageTiles({}, [{ card: card('OP01-025', 'Character', 3, ['OP01-025_p1']), count: 4 }])).toEqual([
      { cardId: 'OP01-025', printing: 'OP01-025', copies: 4 },
    ]);
  });

  it('is empty for an empty deck', () => {
    expect(deckImageTiles({}, [])).toEqual([]);
  });

  it('orders the grid view one entry per card, keeping the counts', () => {
    expect(deckGridOrder(lines).map((l) => [l.card.id, l.count])).toEqual([
      ['OP01-013', 2],
      ['OP01-016', 4],
      ['OP01-025', 4],
      ['OP02-001', 1],
      ['OP01-026', 2],
      ['OP01-030', 1],
    ]);
  });
});

describe('grid maths', () => {
  it('sizes cards 5 wide by 7 tall', () => {
    expect(cardHeight(160)).toBe(224);
    expect(cardHeight(229)).toBe(320);
    expect(cardWidth(696)).toBe(497);
    expect(cardWidth(640)).toBe(457);
  });

  it('picks the grid with the largest tiles', () => {
    expect(fitGrid(15, 991, 696, 240)).toEqual({ columns: 5, rows: 3, tileWidth: 160 });
    expect(fitGrid(4, 1000, 1000, 1000)).toEqual({ columns: 2, rows: 2, tileWidth: 352 });
    expect(fitGrid(1, 984, 988, 300)).toEqual({ columns: 1, rows: 1, tileWidth: 300 });
  });

  it('prefers more columns on a tie, so rows fill first', () => {
    expect(fitGrid(3, 1000, 1000, 100)).toEqual({ columns: 3, rows: 1, tileWidth: 100 });
  });

  it('has no grid without tiles', () => {
    expect(fitGrid(0, 1000, 1000, 100)).toEqual({ columns: 0, rows: 0, tileWidth: 0 });
  });
});

describe('deckImageFrame', () => {
  it('lays out landscape: Leader left, grid right, footer below', () => {
    const f = deckImageFrame('landscape', 15);
    expect([f.width, f.height]).toEqual([1600, 900]);
    expect(f.leader).toEqual({ x: 40, y: 40, w: 497, h: 696 });
    expect(f.leaderRadius).toBe(24);
    expect(f.tiles).toHaveLength(15);
    expect(f.tiles[0]).toEqual({ rect: { x: 569, y: 40, w: 160, h: 224 }, badge: { cx: 695, cy: 230, r: 26, fontSize: 23 } });
    expect(f.tiles[14].rect).toEqual({ x: 1257, y: 512, w: 160, h: 224 });
    expect(f.tileRadius).toBe(8);
    expect(f.footer).toEqual({ x: 40, y: 760, w: 1520, h: 100 });
    expect(f.stripe).toEqual({ x: 40, y: 745, w: 1520, h: 6 });
    expect(f.title).toEqual({ x: 40, baseline: 802, fontSize: 40, maxWidth: 1520 });
    expect(f.subtitle).toEqual({ x: 40, baseline: 844, fontSize: 24, maxWidth: 744 });
    expect(f.credit).toEqual({ x: 1560, baseline: 844, fontSize: 24, align: 'right', maxWidth: 744 });
  });

  it('lays out portrait: Leader on top, grid below, footer at the bottom', () => {
    const f = deckImageFrame('portrait', 12);
    expect([f.width, f.height]).toEqual([1080, 1920]);
    expect(f.leader).toEqual({ x: 311, y: 48, w: 457, h: 640 });
    expect(f.tiles[0]).toEqual({ rect: { x: 48, y: 720, w: 229, h: 320 }, badge: { cx: 227, cy: 990, r: 38, fontSize: 34 } });
    expect(f.tiles[11].rect).toEqual({ x: 771, y: 1384, w: 229, h: 320 });
    expect(f.tileRadius).toBe(11);
    expect(f.footer).toEqual({ x: 48, y: 1732, w: 984, h: 140 });
    expect(f.title).toEqual({ x: 48, baseline: 1784, fontSize: 52, maxWidth: 984 });
    expect(f.subtitle).toEqual({ x: 48, baseline: 1826, fontSize: 30, maxWidth: 984 });
    expect(f.credit).toEqual({ x: 48, baseline: 1864, fontSize: 26, align: 'left', maxWidth: 984 });
  });

  it('keeps a few cards smaller than the Leader', () => {
    expect(deckImageFrame('portrait', 1).tiles[0].rect).toEqual({ x: 48, y: 720, w: 300, h: 420 });
    expect(deckImageFrame('landscape', 1).tiles[0].rect.w).toBe(240);
  });

  it('puts a few cards side by side, from the top left', () => {
    const f = deckImageFrame('landscape', 2);
    expect(f.tiles.map((t) => t.rect)).toEqual([
      { x: 569, y: 40, w: 240, h: 336 },
      { x: 821, y: 40, w: 240, h: 336 },
    ]);
  });

  it('fits a full deck of singles', () => {
    const f = deckImageFrame('landscape', 50);
    expect(f.tiles[0].rect).toEqual({ x: 569, y: 40, w: 88, h: 123 });
    expect(f.tiles[0].badge).toEqual({ cx: 639, cy: 145, r: 14, fontSize: 12 });
    expect(f.tiles[49].rect).toEqual({ x: 1469, y: 580, w: 88, h: 123 });
  });

  it('has no tiles for an empty deck', () => {
    expect(deckImageFrame('landscape', 0).tiles).toEqual([]);
  });
});

describe('stripeSegments', () => {
  it('splits the stripe evenly, the last segment taking the remainder', () => {
    expect(stripeSegments({ x: 40, y: 745, w: 1520, h: 6 }, 3)).toEqual([
      { x: 40, y: 745, w: 506, h: 6 },
      { x: 546, y: 745, w: 506, h: 6 },
      { x: 1052, y: 745, w: 508, h: 6 },
    ]);
    expect(stripeSegments({ x: 0, y: 0, w: 10, h: 2 }, 1)).toEqual([{ x: 0, y: 0, w: 10, h: 2 }]);
    expect(stripeSegments({ x: 0, y: 0, w: 10, h: 2 }, 0)).toEqual([]);
  });
});

describe('text', () => {
  it('writes the badge', () => {
    expect(badgeText(4)).toBe('×4');
  });

  it('writes the footer', () => {
    expect(deckImageCaption(' Red Zoro ', { name: 'Roronoa Zoro', colors: ['Red'] }, 50)).toEqual({
      title: 'Red Zoro',
      subtitle: 'Red · Roronoa Zoro · 50 cards',
      credit: 'Made with LogPoseDeck · optcg.chezley-1997.workers.dev',
    });
    expect(deckImageCaption('', { name: 'Uta', colors: ['Red', 'Purple'] }, 32).subtitle).toBe('Red/Purple · Uta · 32/50 cards');
    expect(deckImageCaption('', null, 0)).toMatchObject({ title: 'Untitled deck', subtitle: 'No Leader · 0/50 cards' });
  });

  it('names the file', () => {
    expect(deckImageFileName('Red Zoro', 'landscape')).toBe('red-zoro-landscape.png');
    expect(deckImageFileName('  Él Niño!! (v2) ', 'portrait')).toBe('el-nino-v2-portrait.png');
    expect(deckImageFileName('!!!', 'landscape')).toBe('deck-landscape.png');
    expect(deckImageFileName(`${'a'.repeat(59)} bcd`, 'portrait')).toBe(`${'a'.repeat(59)}-portrait.png`);
  });
});
