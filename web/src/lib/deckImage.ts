// Share a deck as an image: the layout maths behind the deck builder's
// "Share as image".
//
// The picture shows the Leader large (left in landscape, top in portrait),
// then a grid of the main deck (filled row by row from the top left) with one tile per art played and a copy-count
// badge on each, then a footer with the deck's name, the Leader's colours and
// name, the card count and the app's name and address.
//
// `deckGridOrder` is also the order of the deck builder's grid view.
//
// Everything here is plain numbers so every platform draws the same picture:
// the website draws it on a canvas (DeckImage.tsx), iOS with ImageRenderer
// (DeckImageView.swift), Android on a Bitmap (DeckImageRenderer.kt).
// Ports: OnePieceTCG/OnePieceTCG/DeckBuilding/DeckImage.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/DeckImage.kt —
// change them together with their tests (deckImage.test.ts,
// DeckImageTests.swift, DeckImageTest.kt).

import { APP_NAME } from './legal';
import { artSplit } from './printings';
import type { Card, Deck } from './types';

export type DeckImageLayout = 'landscape' | 'portrait';

export const DECK_IMAGE_LAYOUTS: Record<DeckImageLayout, { name: string; hint: string }> = {
  landscape: { name: 'Landscape', hint: 'For X and Discord' },
  portrait: { name: 'Portrait', hint: 'For phone stories' },
};

/** Address printed in the footer: the public website. */
export const DECK_IMAGE_URL = 'optcg.chezley-1997.workers.dev';

/** Cards are 5 wide by 7 tall (63 × 88 mm, rounded). */
const ASPECT_W = 5;
const ASPECT_H = 7;
/** Space between tiles. */
const GAP = 12;
/** Space between the Leader and the grid, and above the footer. */
const SECTION_GAP = 32;
const FOOTER_GAP = 24;

const MAIN_DECK_SIZE = 50;

export interface Rect {
  x: number;
  y: number;
  w: number;
  h: number;
}

/** One tile of the grid: one art of one card and the copies played in it. */
export interface DeckImageTile {
  cardId: string;
  /** Printing shown (`OP01-025_p1`, or the card ID for the standard art). */
  printing: string;
  copies: number;
}

export interface DeckImageBadge {
  /** Centre and radius of the copy-count circle. */
  cx: number;
  cy: number;
  r: number;
  fontSize: number;
}

export interface DeckImageFrame {
  width: number;
  height: number;
  leader: Rect;
  tiles: Array<{ rect: Rect; badge: DeckImageBadge }>;
  /** Corner radius of the grid's cards and of the Leader. */
  tileRadius: number;
  leaderRadius: number;
  /** Leader colours as a thin bar above the footer (see `stripeSegments`). */
  stripe: Rect;
  footer: Rect;
  title: { x: number; baseline: number; fontSize: number; maxWidth: number };
  subtitle: { x: number; baseline: number; fontSize: number; maxWidth: number };
  /** The credit is right-aligned at `x` in landscape, left-aligned in portrait. */
  credit: { x: number; baseline: number; fontSize: number; align: 'left' | 'right'; maxWidth: number };
}

type TileCard = Pick<Card, 'id' | 'category' | 'cost' | 'variants'>;

const CATEGORY_ORDER = ['Character', 'Event', 'Stage'];

function categoryRank(category: string): number {
  const i = CATEGORY_ORDER.indexOf(category);
  return i < 0 ? CATEGORY_ORDER.length : i;
}

/**
 * The order of a deck shown as a grid (the shared picture and the deck
 * builder's grid view): Characters, then Events, then Stages (anything else
 * last), each by cost (no cost last), then card number. Lines without copies
 * are dropped.
 */
export function deckGridOrder<T extends { card: Pick<Card, 'id' | 'category' | 'cost'>; count: number }>(lines: T[]): T[] {
  return lines
    .filter((l) => l.count > 0)
    .slice()
    .sort((a, b) => {
      const byCategory = categoryRank(a.card.category) - categoryRank(b.card.category);
      if (byCategory) return byCategory;
      const ca = a.card.cost ?? Number.MAX_SAFE_INTEGER;
      const cb = b.card.cost ?? Number.MAX_SAFE_INTEGER;
      if (ca !== cb) return ca - cb;
      return a.card.id < b.card.id ? -1 : a.card.id > b.card.id ? 1 : 0;
    });
}

/**
 * The picture's tiles, in `deckGridOrder`. A card played in several arts gets
 * one tile per art, in printing order.
 */
export function deckImageTiles(deck: Pick<Deck, 'art' | 'artCopies'>, lines: Array<{ card: TileCard; count: number }>): DeckImageTile[] {
  return deckGridOrder(lines).flatMap(({ card, count }) =>
    artSplit(deck, card, count).map((s) => ({ cardId: card.id, printing: s.printing, copies: s.copies })),
  );
}

/**
 * Columns, rows and tile width that make `count` tiles as large as possible
 * (but no wider than `maxWidth`) inside `width` × `height`. Ties go to more
 * columns, so a short deck fills a row before starting the next. Integer maths only, so every platform gets the same numbers.
 */
export function fitGrid(
  count: number,
  width: number,
  height: number,
  maxWidth: number,
  gap = GAP,
): { columns: number; rows: number; tileWidth: number } {
  if (count <= 0) return { columns: 0, rows: 0, tileWidth: 0 };
  let best = { columns: 1, rows: count, tileWidth: -1 };
  for (let columns = 1; columns <= count; columns++) {
    const rows = Math.ceil(count / columns);
    const byWidth = Math.floor((width - (columns - 1) * gap) / columns);
    const byHeight = Math.floor(((height - (rows - 1) * gap) * ASPECT_W) / (rows * ASPECT_H));
    const tileWidth = Math.max(0, Math.min(byWidth, byHeight, maxWidth));
    if (tileWidth >= best.tileWidth) best = { columns, rows, tileWidth };
  }
  return best;
}

/** Height of a card `width` wide. */
export function cardHeight(width: number): number {
  return Math.floor((width * ASPECT_H) / ASPECT_W);
}

/** Width of a card `height` tall. */
export function cardWidth(height: number): number {
  return Math.floor((height * ASPECT_W) / ASPECT_H);
}

function badgeFor(rect: Rect): DeckImageBadge {
  const r = Math.max(12, Math.floor(rect.w / 6));
  const inset = Math.floor(r / 3);
  return { cx: rect.x + rect.w - r - inset, cy: rect.y + rect.h - r - inset, r, fontSize: Math.floor((r * 9) / 10) };
}

/** Lays `count` tiles (at most `maxWidth` wide) out in `area` from its top-left corner, filling rows left to right. */
export function gridRects(count: number, area: Rect, maxWidth: number, gap = GAP): Rect[] {
  const { columns, tileWidth } = fitGrid(count, area.w, area.h, maxWidth, gap);
  if (!columns) return [];
  const tileHeight = cardHeight(tileWidth);
  const x0 = area.x;
  const y0 = area.y;
  return Array.from({ length: count }, (_, i) => ({
    x: x0 + (i % columns) * (tileWidth + gap),
    y: y0 + Math.floor(i / columns) * (tileHeight + gap),
    w: tileWidth,
    h: tileHeight,
  }));
}

/** Where everything goes in a picture of `tileCount` tiles. */
export function deckImageFrame(layout: DeckImageLayout, tileCount: number): DeckImageFrame {
  const landscape = layout === 'landscape';
  const width = landscape ? 1600 : 1080;
  const height = landscape ? 900 : 1920;
  const pad = landscape ? 40 : 48;
  const footerH = landscape ? 100 : 140;
  const footer: Rect = { x: pad, y: height - pad - footerH, w: width - 2 * pad, h: footerH };
  const contentBottom = footer.y - FOOTER_GAP;

  let leader: Rect;
  let area: Rect;
  if (landscape) {
    const h = contentBottom - pad;
    leader = { x: pad, y: pad, w: cardWidth(h), h };
    const x = pad + leader.w + SECTION_GAP;
    area = { x, y: pad, w: width - pad - x, h };
  } else {
    const h = 640;
    const w = cardWidth(h);
    leader = { x: Math.floor((width - w) / 2), y: pad, w, h };
    const y = pad + h + SECTION_GAP;
    area = { x: pad, y, w: width - 2 * pad, h: contentBottom - y };
  }

  // Capped so a deck of a few cards doesn't get tiles larger than its Leader.
  const rects = gridRects(tileCount, area, landscape ? 240 : 300);
  const tileRadius = rects.length ? Math.max(4, Math.floor(rects[0].w / 20)) : 4;
  const titleSize = landscape ? 40 : 52;
  const subtitleSize = landscape ? 24 : 30;
  const creditSize = landscape ? 24 : 26;
  return {
    width,
    height,
    leader,
    leaderRadius: Math.floor(leader.w / 20),
    tiles: rects.map((rect) => ({ rect, badge: badgeFor(rect) })),
    tileRadius,
    stripe: { x: pad, y: footer.y - Math.floor(FOOTER_GAP / 2) - 3, w: footer.w, h: 6 },
    footer,
    title: { x: pad, baseline: footer.y + (landscape ? 42 : 52), fontSize: titleSize, maxWidth: footer.w },
    subtitle: { x: pad, baseline: footer.y + (landscape ? 84 : 94), fontSize: subtitleSize, maxWidth: landscape ? Math.floor(footer.w / 2) - 16 : footer.w },
    credit: landscape
      ? { x: width - pad, baseline: footer.y + 84, fontSize: creditSize, align: 'right', maxWidth: Math.floor(footer.w / 2) - 16 }
      : { x: pad, baseline: footer.y + 132, fontSize: creditSize, align: 'left', maxWidth: footer.w },
  };
}

/** The stripe split into one equal segment per colour; the last takes the remainder. */
export function stripeSegments(stripe: Rect, count: number): Rect[] {
  if (count <= 0) return [];
  const w = Math.floor(stripe.w / count);
  return Array.from({ length: count }, (_, i) => ({
    x: stripe.x + i * w,
    y: stripe.y,
    w: i === count - 1 ? stripe.w - i * w : w,
    h: stripe.h,
  }));
}

/** The text on a copy-count badge. */
export function badgeText(copies: number): string {
  return `×${copies}`;
}

/** The footer's three lines. */
export function deckImageCaption(
  deckName: string,
  leader: Pick<Card, 'name' | 'colors'> | null,
  mainDeckCount: number,
): { title: string; subtitle: string; credit: string } {
  const cards = mainDeckCount === MAIN_DECK_SIZE ? `${MAIN_DECK_SIZE} cards` : `${mainDeckCount}/${MAIN_DECK_SIZE} cards`;
  const parts = leader ? [leader.colors.join('/'), leader.name, cards].filter(Boolean) : ['No Leader', cards];
  return {
    title: deckName.trim() || 'Untitled deck',
    subtitle: parts.join(' · '),
    credit: `Made with ${APP_NAME} · ${DECK_IMAGE_URL}`,
  };
}

/** File name for the saved picture: `red-zoro-landscape.png`. */
export function deckImageFileName(deckName: string, layout: DeckImageLayout): string {
  const slug = deckName
    .toLowerCase()
    .normalize('NFKD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 60)
    .replace(/-+$/, '');
  return `${slug || 'deck'}-${layout}.png`;
}
