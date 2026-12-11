import { readdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  banRefusal,
  bansAddedBy,
  banViolations,
  describeBan,
  describeRefusal,
  formatChangeRefusal,
  importFormat,
  importRefusal,
  violationLabel,
} from './banList';
import {
  ALWAYS_LEGAL,
  blocksFromCatalog,
  FIRST_ROTATION,
  firstLegalBlock,
  FIXED_BLOCKS,
  isRotatedOut,
  ROTATION_LIST_URL,
  ROTATION_UPDATED,
  ROTATION_URL,
  rotationDate,
  setCardBlocks,
  standardBlock,
} from './rotation';

// Same cases as OnePieceTCGTests/RotationTests.swift and android/app/src/test/…/domain/RotationTest.kt.
const day = (y: number, m: number, d: number) => new Date(y, m - 1, d);
const TODAY = day(2026, 12, 10);
const BLOCKS: Record<string, number> = {
  'OP01-001': 1, // Roronoa Zoro
  'OP01-004': 1,
  'OP01-016': 1, // Super Parallel Rare: always legal
  'OP01-039': 1, // Bandai counts it as block 4
  'OP03-040': 1, // also banned
  'OP05-001': 2,
  'OP06-116': 2, // banned
};

describe('Standard rotation', () => {
  beforeEach(() => setCardBlocks(BLOCKS));
  afterEach(() => setCardBlocks({}));

  it('moves the oldest legal block up every April 1 from 2026', () => {
    expect(firstLegalBlock(day(2026, 3, 31))).toBe(1);
    expect(firstLegalBlock(day(2026, 4, 1))).toBe(2);
    expect(firstLegalBlock(day(2026, 12, 10))).toBe(2);
    expect(firstLegalBlock(day(2027, 3, 31))).toBe(2);
    expect(firstLegalBlock(day(2027, 4, 1))).toBe(3);
    expect(firstLegalBlock(day(2020, 6, 1))).toBe(1);
  });

  it('names the day a block leaves Standard', () => {
    expect(rotationDate(1)).toBe('April 1, 2026');
    expect(rotationDate(2)).toBe('April 1, 2027');
  });

  it("uses Bandai's fixed blocks and Super Parallel Rares over the printed block", () => {
    expect(standardBlock('OP01-001')).toBe(1);
    expect(standardBlock('OP01-039')).toBe(4);
    expect(standardBlock('OP01-016')).toBeNull();
    expect(standardBlock('OP99-001')).toBeNull();
  });

  it('knows which cards have rotated out', () => {
    expect(isRotatedOut('OP01-001', TODAY)).toBe(true);
    expect(isRotatedOut('OP05-001', TODAY)).toBe(false);
    expect(isRotatedOut('OP01-039', TODAY)).toBe(false);
    expect(isRotatedOut('OP01-016', TODAY)).toBe(false);
    expect(isRotatedOut('OP99-001', TODAY)).toBe(false);
    expect(isRotatedOut('OP01-001', day(2026, 3, 31))).toBe(false);
    expect(isRotatedOut('OP05-001', day(2027, 4, 1))).toBe(true);
    expect(isRotatedOut('OP01-039', day(2029, 3, 31))).toBe(false);
    expect(isRotatedOut('OP01-039', day(2029, 4, 1))).toBe(true);
  });

  it('reads blocks from the catalog', () => {
    expect(blocksFromCatalog([{ id: 'A-001', block: 1 }, { id: 'B-001', block: null }, { id: 'C-001' }])).toEqual({ 'A-001': 1 });
  });

  it('flags rotated-out cards after bans, Leader first, and a banned card only as banned', () => {
    expect(banViolations('OP01-001', ['OP06-116', 'OP05-001', 'OP01-004', 'OP03-040', 'OP01-016'], TODAY)).toEqual([
      { kind: 'banned', id: 'OP03-040' },
      { kind: 'banned', id: 'OP06-116' },
      { kind: 'rotated', id: 'OP01-001', block: 1 },
      { kind: 'rotated', id: 'OP01-004', block: 1 },
    ]);
    expect(banViolations('OP05-001', ['OP01-039', 'OP01-016'], TODAY)).toEqual([]);
    expect(banViolations('OP01-001', ['OP01-004'], day(2026, 3, 31))).toEqual([]);
  });

  it('tournament decks refuse rotated-out cards; casual decks allow them', () => {
    expect(bansAddedBy('OP01-004', 'OP05-001', [], TODAY)).toEqual([{ kind: 'rotated', id: 'OP01-004', block: 1 }]);
    expect(bansAddedBy('OP01-004', 'OP05-001', ['OP01-004'], TODAY)).toEqual([]);
    expect(banRefusal('tournament', 'OP01-004', 'OP05-001', [], TODAY)).toEqual({ kind: 'rotated', id: 'OP01-004', block: 1 });
    expect(banRefusal('tournament', 'OP01-001', null, [], TODAY)).toEqual({ kind: 'rotated', id: 'OP01-001', block: 1 });
    expect(banRefusal('casual', 'OP01-004', 'OP05-001', [], TODAY)).toBeNull();
  });

  it('describes rotated-out cards', () => {
    const v = { kind: 'rotated', id: 'OP01-001', block: 1 } as const;
    expect(describeBan(v, () => 'Roronoa Zoro')).toBe('Roronoa Zoro (OP01-001) is a block 1 card and left Standard on April 1, 2026.');
    expect(describeBan(v)).toBe('OP01-001 is a block 1 card and left Standard on April 1, 2026.');
    expect(describeRefusal(v)).toBe(
      'OP01-001 is a block 1 card and left Standard on April 1, 2026. Competitive decks follow Standard rotation: make it a Casual deck to play it anyway.',
    );
  });

  it('labels a list of problems', () => {
    expect(violationLabel([])).toBeNull();
    expect(violationLabel([{ kind: 'rotated', id: 'OP01-001', block: 1 }])).toBe('Rotated out');
    expect(violationLabel([{ kind: 'rotated', id: 'OP01-001', block: 1 }, { kind: 'banned', id: 'OP06-116' }])).toBe('Banned');
  });

  it('only lets a Standard-legal deck become a tournament deck', () => {
    expect(formatChangeRefusal('tournament', 'OP01-001', ['OP01-004'], TODAY)).toBe(
      'This deck breaks Standard rotation (2 problems). Remove the rotated-out cards before making it a Competitive deck.',
    );
    expect(formatChangeRefusal('tournament', 'OP05-001', ['OP06-116', 'OP01-004'], TODAY)).toBe(
      'This deck breaks the ban list and Standard rotation (2 problems). Remove the banned and rotated-out cards before making it a Competitive deck.',
    );
    expect(formatChangeRefusal('tournament', 'OP05-001', ['OP06-116'], TODAY)).toBe(
      'This deck breaks the ban list (1 problem). Remove the banned cards before making it a Competitive deck.',
    );
    expect(formatChangeRefusal('casual', 'OP01-001', ['OP01-004'], TODAY)).toBeNull();
  });

  it('imports lists with rotated-out cards as casual decks', () => {
    expect(importFormat('OP05-001', ['OP01-004'], TODAY)).toBe('casual');
    expect(importFormat('OP05-001', ['OP01-039'], TODAY)).toBe('tournament');
    expect(importRefusal('tournament', 'OP05-001', ['OP01-004'], TODAY)).toBe(
      'This list breaks Standard rotation (1 problem), so it can only be a Casual deck.',
    );
    expect(importRefusal('casual', 'OP05-001', ['OP01-004'], TODAY)).toBeNull();
  });

  it('matches the iOS and Android apps', () => {
    const read = (path: string) => readFileSync(fileURLToPath(new URL(path, import.meta.url)), 'utf8');
    const swift = read('../../../OnePieceTCG/OnePieceTCG/DeckBuilding/Rotation.swift');
    const kotlin = read('../../../android/app/src/main/java/com/chezley/onepiecetcg/domain/Rotation.kt');
    for (const source of [swift, kotlin]) {
      for (const s of [ROTATION_URL, ROTATION_LIST_URL, ROTATION_UPDATED, FIRST_ROTATION]) expect(source).toContain(`"${s}"`);
      for (const id of ALWAYS_LEGAL) expect(source).toContain(`"${id}"`);
      for (const [id, block] of Object.entries(FIXED_BLOCKS)) expect(source).toMatch(new RegExp(`"${id}"(:| to) ${block}\\b`));
      const ids = [...source.matchAll(/"([A-Z]+\d*-\d{3})"/g)].map((m) => m[1]);
      const known = new Set([...ALWAYS_LEGAL, ...Object.keys(FIXED_BLOCKS)]);
      expect(ids.filter((id) => !known.has(id))).toEqual([]);
    }
  });

  it("bundles every card's block for the native apps (run tools/build_blocks.py)", () => {
    const dir = new URL('../../../OnePieceTCG/OnePieceTCG/CatalogData/', import.meta.url);
    const cards = readdirSync(fileURLToPath(dir))
      .filter((f) => f.endsWith('.json'))
      .flatMap((f) => JSON.parse(readFileSync(fileURLToPath(new URL(f, dir)), 'utf8')).cards as Array<{ id: string; blockIcon?: number | null }>)
      .map((c) => ({ id: c.id, block: c.blockIcon }));
    const bundled = JSON.parse(readFileSync(fileURLToPath(new URL('../../../OnePieceTCG/OnePieceTCG/Rotation/blocks.json', import.meta.url)), 'utf8'));
    expect(bundled).toEqual(blocksFromCatalog(cards));
  });
});
