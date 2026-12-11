// Standard rotation: Bandai's Block Number System. From April 1, 2026, Standard
// (Championships and official events) allows about three years of cards, picked by the
// block number printed in a card's lower right corner. Ports:
// OnePieceTCG/OnePieceTCG/DeckBuilding/Rotation.swift and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/Rotation.kt. Change them together:
// rotation.test.ts checks that every card number here also appears in the Swift and Kotlin files.
//
// Sources (Bandai):
//  - https://en.onepiece-cardgame.com/topics/013.php: the system. Boosters 1–4 are block 1,
//    5–8 block 2 and so on. April 2026 – March 2027 allows blocks 2 to 5, April 2027 – March 2028
//    blocks 3 to 6: the oldest legal block moves up by one every April 1.
//  - https://en.onepiece-cardgame.com/news/blockicon-card.html: card numbers whose block Bandai
//    changed. Super Parallel Rares (block "X") stay legal; a short list is treated as block 4
//    whatever its printings say; a reprint with a newer block number makes every printing of
//    that card number legal (the catalog already keeps a card's highest block, see
//    tools/fetch_catalog.py). When Bandai updates the page, update ALWAYS_LEGAL, FIXED_BLOCKS and
//    ROTATION_UPDATED here, in the Swift file and in the Kotlin file.
//
// Each card's printed block comes from the catalog (`blockIcon` in CatalogData/, also
// OnePieceTCG/OnePieceTCG/Rotation/blocks.json for the native apps) and is registered with
// `setCardBlocks` when the catalog loads. A card without a known block number is legal.

/** How Bandai's Block Number System works. */
export const ROTATION_URL = 'https://en.onepiece-cardgame.com/topics/013.php';
/** Bandai's list of card numbers whose block changed. */
export const ROTATION_LIST_URL = 'https://en.onepiece-cardgame.com/news/blockicon-card.html';
/** When Bandai last updated that list (YYYY-MM-DD). */
export const ROTATION_UPDATED = '2026-11-20';

/** The first rotation (YYYY-MM-DD): block 1 left Standard. Before it every block was legal. */
export const FIRST_ROTATION = '2026-04-01';
const FIRST_ROTATION_YEAR = 2026;

/** Super Parallel Rare card numbers (block "X"): legal in Standard whatever block their other printings carry. */
export const ALWAYS_LEGAL: string[] = [
  'EB01-006', 'EB02-061', 'EB03-061', 'EB04-044', 'EB05-014', 'OP01-016',
  'OP01-120', 'OP02-013', 'OP03-122', 'OP04-083', 'OP05-069', 'OP05-074',
  'OP05-119', 'OP06-118', 'OP06-119', 'OP07-051', 'OP08-118', 'OP09-004',
  'OP09-051', 'OP09-093', 'OP09-118', 'OP09-119', 'OP10-119', 'OP11-118',
  'OP12-118', 'OP13-118', 'OP13-119', 'OP13-120', 'OP14-119', 'OP15-118',
  'OP16-063', 'OP16-065', 'OP16-073', 'OP17-005', 'OP17-022', 'OP17-062',
  'OP17-112', 'OP17-118', 'OP18-031', 'OP18-065',
];

/** Card numbers Bandai treats as a given block whatever their printings say (legal until March 31, 2029). */
export const FIXED_BLOCKS: Record<string, number> = {
  'OP01-039': 4,
  'OP01-055': 4,
  'OP02-005': 4,
  'OP02-068': 4,
  'OP03-008': 4,
  'OP03-044': 4,
  'OP03-048': 4,
  'OP03-072': 4,
  'OP03-097': 4,
  'OP04-016': 4,
  'OP04-077': 4,
  'OP04-096': 4,
  'ST01-011': 4,
  'ST02-007': 4,
  'ST06-008': 4,
};

let printedBlocks: Record<string, number> = {};

/** Registers each card's printed block (card number → block), from the catalog. Replaces what was there. */
export function setCardBlocks(blocks: Record<string, number>): void {
  printedBlocks = { ...blocks };
}

/** Card number → block for every catalog card with a block number. */
export function blocksFromCatalog(cards: Array<{ id: string; block?: number | null }>): Record<string, number> {
  const out: Record<string, number> = {};
  for (const c of cards) if (typeof c.block === 'number') out[c.id] = Math.max(c.block, out[c.id] ?? c.block);
  return out;
}

/** The oldest block legal in Standard on `today` (1 before the first rotation, 2 from April 1, 2026, 3 from April 1, 2027…). */
export function firstLegalBlock(today: Date = new Date()): number {
  const april = today.getMonth() >= 3; // getMonth is 0-based: 3 is April.
  const season = today.getFullYear() - (april ? 0 : 1); // The year the current Standard season began.
  return Math.max(1, season - FIRST_ROTATION_YEAR + 2);
}

/** The date `block` left (or leaves) Standard, as "April 1, 2026". */
export function rotationDate(block: number): string {
  return `April 1, ${FIRST_ROTATION_YEAR + block - 1}`;
}

/** The block Standard counts `id` as: Bandai's fixed block, else the printed one; null for "X" and unknown cards. */
export function standardBlock(id: string): number | null {
  if (ALWAYS_LEGAL.includes(id)) return null;
  return FIXED_BLOCKS[id] ?? printedBlocks[id] ?? null;
}

/** Whether `id` has rotated out of Standard on `today`. */
export function isRotatedOut(id: string, today: Date = new Date()): boolean {
  const block = standardBlock(id);
  return block !== null && block < firstLegalBlock(today);
}
