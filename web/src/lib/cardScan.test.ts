import { describe, expect, it } from 'vitest';
import { watchView, type WatchView } from './artMatch';
import { ScanStabilizer, confirmIds, matchCardIds, parseSlabLabel, scanTallyLabel, showsName, slabGrading } from './cardScan';

// Same cases as OnePieceTCGTests/CardScanTests.swift and android/.../domain/CardScanTest.kt.
const CATALOG = new Set(['OP05-119', 'OP01-120', 'OP01-001', 'ST01-001', 'EB01-001', 'PRB01-001', 'P-001']);
const match = (text: string) => matchCardIds(text, CATALOG);

describe('matchCardIds', () => {
  it('reads clean card numbers of every format', () => {
    expect(match('OP05-119 SEC')).toEqual(['OP05-119']);
    expect(match('ST01-001')).toEqual(['ST01-001']);
    expect(match('EB01-001')).toEqual(['EB01-001']);
    expect(match('PRB01-001')).toEqual(['PRB01-001']);
    expect(match('P-001 P')).toEqual(['P-001']);
    expect(match('op05-119')).toEqual(['OP05-119']);
  });

  it('allows for OCR noise', () => {
    expect(match('0P05-ll9')).toEqual(['OP05-119']);
    expect(match('OPO5-1I9')).toEqual(['OP05-119']);
    expect(match('OP05 119')).toEqual(['OP05-119']);
    expect(match('OP05119')).toEqual(['OP05-119']);
    expect(match('OP05 - 119')).toEqual(['OP05-119']);
    expect(match('ST01–001')).toEqual(['ST01-001']);
    expect(match('5T01-001')).toEqual(['ST01-001']);
    expect(match('E801-001')).toEqual(['EB01-001']);
    expect(match('PR801-OO1')).toEqual(['PRB01-001']);
    expect(match('P001')).toEqual(['P-001']);
    // Real OCR of a card's bottom line: the rarity (SEC) read as digits.
    expect(match('The Four Emperors/Straw Hat Crew 0P05-11968 @')).toEqual(['OP05-119']);
  });

  it('only accepts catalog IDs, at the start of a word', () => {
    expect(match('OP99-999')).toEqual([]);
    expect(match('UP-001')).toEqual([]);
    expect(match('MONKEY.D.LUFFY 5000 +1000')).toEqual([]);
    expect(match('')).toEqual([]);
  });

  it('lists every card number once, in reading order', () => {
    expect(match('OP01-120 SR\nST01-001 C\nOP01-120')).toEqual(['OP01-120', 'ST01-001']);
  });
});

describe('parseSlabLabel', () => {
  it('reads a PSA label', () => {
    const text = '2022 ONE PIECE JAPANESE ROMANCE DAWN\n#120 SHANKS - ALT ART\nGEM MT 10\n71234567\nPSA';
    expect(parseSlabLabel(text)).toEqual({ company: 'PSA', grade: 10, certNumber: '71234567', variety: 'ALT ART' });
  });

  it('reads the art’s variety off the label', () => {
    const luffy =
      '2025 ONE PIECE OP13 EN #118\nMONKEY D. LUFFY\nMANGA ALTERNATE ART\nGEM MT 10\n148961967\nPSA\n6 7000\nDouble Attack\nOn Play If your Leader is multicolored\nMonkey.D.Luffy\nOP13-118';
    expect(parseSlabLabel(luffy)).toEqual({ company: 'PSA', grade: 10, certNumber: '148961967', variety: 'MANGA ALTERNATE ART' });
    expect(parseSlabLabel('PSA\nGEM MT 10\nRED  MANGA\nALTERNATE ART\n148961968')?.variety).toBe('RED MANGA ALTERNATE ART');
    expect(parseSlabLabel('PSA GEM MT 10 SHANKS PARALLEL 71234567')?.variety).toBe('PARALLEL');
    expect(parseSlabLabel('PSA GEM MT 10 SP CARD 71234567')?.variety).toBe('SP CARD');
    // A card's own text names no variety.
    expect(parseSlabLabel('PSA GEM MT 10 OP05-119 MONKEY.D.LUFFY Rush DON!! -1 71234567')?.variety).toBeUndefined();
  });

  it('reads a PSA label with OCR noise', () => {
    expect(parseSlabLabel('PSA OP05-119 MONKEY.D.LUFFY\nGEM MT 1O\n81234567')).toEqual({ company: 'PSA', grade: 10, certNumber: '81234567' });
    expect(parseSlabLabel('psa\nNM-MT 8\n61234567')).toEqual({ company: 'PSA', grade: 8, certNumber: '61234567' });
  });

  it('reads a BGS label and skips the subgrades', () => {
    const text = 'BECKETT GRADING SERVICES\nONE PIECE OP01-120 SHANKS\nCENTERING 9.5 CORNERS 9.0\nEDGES 9.5 SURFACE 9.5\n9 .5 GEM MINT\n0012345678';
    expect(parseSlabLabel(text)).toEqual({ company: 'BGS', grade: 9.5, certNumber: '0012345678' });
  });

  it('reads a BGS Black Label', () => {
    expect(parseSlabLabel('BECKETT BLACK LABEL\n10 PRISTINE\n0012345679')).toEqual({
      company: 'BGS',
      grade: 10,
      certNumber: '0012345679',
      blackLabel: true,
    });
  });

  it('reads CGC, TAG and ARS labels', () => {
    expect(parseSlabLabel('CGC\nPRISTINE 10\nONE PIECE\nST01-001 MONKEY.D.LUFFY\n4012345001')).toEqual({
      company: 'CGC',
      grade: 10,
      certNumber: '4012345001',
    });
    expect(parseSlabLabel('TAG GRADING\nONE PIECE 2023 OP05-119\nMONKEY D LUFFY SEC\n9 MINT\n82345671')).toEqual({
      company: 'TAG',
      grade: 9,
      certNumber: '82345671',
    });
    expect(parseSlabLabel('ARS10+\nOP01-120')).toEqual({ company: 'ARS', grade: 10 });
  });

  it('knows a Beckett label when the name isn’t read', () => {
    const luffy =
      '2025 ONE PIECE\nCARRYING ON HIS WILL JAPANESE\n#OP13118 MONKEY.D.LUFFY\nMANGA ART SEC\nCENTERING 9.5 CORNERS 10\nEDGES 10 SURFACE 10\n10\nPRISTINE\n0021000817';
    const bgs = { company: 'BGS', grade: 10, certNumber: '0021000817', variety: 'MANGA' };
    expect(parseSlabLabel(luffy)).toEqual(bgs);
    expect(parseSlabLabel(luffy + '\nBECKETT')).toEqual(bgs);
    expect(parseSlabLabel('B\nBECKET\nGEM MINT 9.5\nOP01-120')).toEqual({ company: 'BGS', grade: 9.5 });
    // The cert alone, or one subgrade name, is enough / not enough.
    expect(parseSlabLabel('ONE PIECE OP01-120\nGEM MINT 9.5\n0012345678')).toEqual({ company: 'BGS', grade: 9.5, certNumber: '0012345678' });
    expect(parseSlabLabel('OP01-120 SURFACE 10\n71234567')).toBeNull();
  });

  it('is null without a company or a grade', () => {
    expect(parseSlabLabel('OP05-119 MONKEY.D.LUFFY 5000 +1000')).toBeNull();
    expect(parseSlabLabel('PSA\n12345678')).toBeNull();
    expect(parseSlabLabel('')).toBeNull();
  });

  it('turns a reading into a grading', () => {
    expect(slabGrading({ company: 'PSA', grade: 10, certNumber: '71234567' })).toEqual({ company: 'PSA', grade: 10, certNumber: '71234567' });
    expect(slabGrading({ company: 'BGS', grade: 10, blackLabel: true })).toEqual({ company: 'BGS', grade: 10, blackLabel: true });
  });
});

describe('ScanStabilizer', () => {
  it('counts a card once it is read twice in a row', () => {
    const s = new ScanStabilizer(2, 3);
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['A'])).toBeNull();
  });

  it('ignores a read that flickers between cards', () => {
    const s = new ScanStabilizer(2, 3);
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['B'])).toBeNull();
    expect(s.push(['A'])).toBeNull();
    expect(s.push([])).toBeNull();
  });

  it('counts the same card again only after it was out of view', () => {
    const s = new ScanStabilizer(2, 3);
    s.push(['A']);
    expect(s.push(['A'])).toBe('A');
    // Out of view for two frames only: still the same copy.
    expect(s.push([])).toBeNull();
    expect(s.push([])).toBeNull();
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['A'])).toBeNull();
    // Out of view for three frames: the next copy counts.
    s.push([]);
    s.push([]);
    s.push([]);
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['A'])).toBe('A');
  });

  it('counts another card right away, and starts over after a reset', () => {
    const s = new ScanStabilizer(2, 3);
    s.push(['A']);
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['B', 'A'])).toBeNull();
    expect(s.push(['B'])).toBe('B');
    s.reset();
    expect(s.push(['B'])).toBeNull();
    expect(s.push(['B'])).toBe('B');
  });
});

describe('a card whose number is missed', () => {
  it('stays the same copy while its name is in view', () => {
    const s = new ScanStabilizer(2, 3);
    s.push(['A']);
    expect(s.push(['A'])).toBe('A');
    for (let i = 0; i < 5; i++) expect(s.push([], false, shows('A'))).toBeNull();
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['A'])).toBeNull();
    // Another card still counts, whatever name is in view.
    expect(s.push(['B'], true, shows('A'))).toBeNull();
    expect(s.push(['B'], true, shows('A'))).toBe('B');
  });

  it('finds the name despite case, spaces and punctuation', () => {
    expect(showsName('CHARACTER\nMarco\nWhitebeard Pirates', 'Marco')).toBe(true);
    expect(showsName('MONKEY D LUFFY', 'Monkey.D.Luffy')).toBe(true);
    expect(showsName('Portgas.D.Ace', 'Marco')).toBe(false);
    expect(showsName('', 'Marco')).toBe(false);
    expect(showsName('Marco', null)).toBe(false);
    expect(showsName('Marco', '')).toBe(false);
  });
});

/** A made-up card picture: `seed` picks the art, `shift` moves it, `covered` puts a hand over most of it. */
function view(seed: number, shift = 0, covered = false) {
  const width = 96;
  const height = 132;
  const data = new Uint8ClampedArray(width * height * 4);
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const i = (y * width + x) * 4;
      const u = (x + shift) / 9;
      const v = y / 11;
      const hand = covered && x > 20;
      data[i] = hand ? 205 : Math.floor(128 + 120 * Math.sin(u + seed) * Math.cos(v));
      data[i + 1] = hand ? 150 : Math.floor(128 + 120 * Math.sin(v + seed * 2));
      data[i + 2] = hand ? 120 : Math.floor(128 + 120 * Math.cos(u * 0.7 + v * 0.5 + seed * 3));
      data[i + 3] = 255;
    }
  }
  return watchView({ data, width, height }, { x: 0, y: 0, width, height });
}

/** The frame shows this card's name. */
function shows(id: string) {
  return (x: string) => x === id;
}

describe('confirmIds', () => {
  const names: Record<string, string> = { 'OP12-043': 'Kuzan', 'OP12-047': 'Sengoku', 'OP12-048': 'Donquixote Rosinante', 'OP12-046': 'Zephyr(Navy)', 'OP06-047': 'Charlotte Pudding', 'OP05-047': 'Basil Hawkins' };
  const confirm = (ids: string[], text: string) => confirmIds(ids, text, (id) => names[id]);

  it('replaces a misread number by the lookalike whose name is shown', () => {
    expect(confirm(['OP12-048'], 'OP12-048\nCHARACTER\nKuzan\nNavy')).toEqual({ ids: ['OP12-043'], sure: true });
    expect(confirm(['OP12-043'], 'OP12-043\nKuzan')).toEqual({ ids: ['OP12-043'], sure: true });
    expect(confirm(['OP12-046'], 'OP12-046\nZephyr')).toEqual({ ids: ['OP12-046'], sure: true });
  });

  it('also corrects a digit of the set', () => {
    expect(confirm(['OP05-047'], 'OP05-047\nCharlotte Pudding')).toEqual({ ids: ['OP06-047'], sure: true });
  });

  it('puts the number whose name is shown first', () => {
    expect(confirm(['OP12-048', 'OP12-043'], 'Kuzan')).toEqual({ ids: ['OP12-043', 'OP12-048'], sure: true });
  });

  it('is not sure without a name, and ignores names in the effect text', () => {
    expect(confirm(['OP12-048'], 'OP12-048')).toEqual({ ids: ['OP12-048'], sure: false });
    expect(confirm(['OP12-048'], 'cards other than [Kuzan]')).toEqual({ ids: ['OP12-048'], sure: false });
    expect(confirm([], 'Kuzan')).toEqual({ ids: [], sure: false });
  });

  it('needs more reads when not sure', () => {
    const s = new ScanStabilizer(2, 3);
    for (let i = 0; i < 3; i++) expect(s.push(['A'], false)).toBeNull();
    expect(s.push(['A'], false)).toBe('A');
  });
});

describe('another copy put on top of the last', () => {
  const card = view(1);
  const copy = view(1, 4);
  const hand = view(1, 0, true);
  const other = view(3);
  const see = (s: ScanStabilizer, v: WatchView, times: number) => {
    for (let i = 0; i < times; i++) s.see(v);
  };
  /** A counted, and lies still. */
  const counted = () => {
    const s = new ScanStabilizer(2, 3);
    s.push(['A']);
    expect(s.push(['A'])).toBe('A');
    see(s, card, 4);
    return s;
  };

  it('counts once it lies still', () => {
    const s = counted();
    see(s, hand, 3);
    // Still covered: not yet, even if the number shows.
    expect(s.push(['A'])).toBeNull();
    see(s, copy, 4);
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['A'])).toBeNull();
  });

  it('counts when only the name is read', () => {
    const s = counted();
    see(s, hand, 3);
    see(s, copy, 4);
    expect(s.push([], false, shows('A'))).toBe('A');
    expect(s.push([], false, shows('A'))).toBeNull();
  });

  it('counts every copy, also when they come faster than text is read', () => {
    const s = counted();
    for (const shift of [4, 8]) {
      see(s, hand, 3);
      see(s, view(1, shift), 4);
    }
    // Frames without any text lose nothing.
    for (let i = 0; i < 5; i++) expect(s.push([])).toBeNull();
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['A'])).toBeNull();
  });

  it('does not count a card that lies still or moves a little', () => {
    const s = counted();
    see(s, card, 5);
    see(s, copy, 5);
    see(s, card, 5);
    expect(s.push(['A'])).toBeNull();
  });

  it('does not count a hand that passes, or the copy below when the top one is taken off', () => {
    const s = counted();
    see(s, hand, 3);
    see(s, card, 4);
    expect(s.push(['A'])).toBeNull();
    see(s, hand, 3);
    see(s, copy, 4);
    expect(s.push(['A'])).toBe('A');
    see(s, hand, 3);
    see(s, card, 4);
    expect(s.push(['A'])).toBeNull();
  });

  it('counts nothing while the card lies still, whatever is read', () => {
    const s = counted();
    for (let i = 0; i < 20; i++) {
      see(s, card, 2);
      expect(s.push([i % 10 < 5 ? 'B' : 'A'], i % 2 === 0)).toBeNull();
    }
    for (let i = 0; i < 5; i++) expect(s.push([])).toBeNull();
    expect(s.push(['A'])).toBeNull();
  });

  it('counts something that looks different only by its number', () => {
    const s = counted();
    see(s, hand, 3);
    see(s, other, 15);
    // This text may be from before.
    expect(s.push(['A'])).toBeNull();
    expect(s.push(['B'])).toBeNull();
    expect(s.push(['B'])).toBe('B');
    // A copy that landed askew.
    const t = counted();
    see(t, hand, 3);
    see(t, other, 4);
    expect(t.push(['A'])).toBeNull();
    expect(t.push(['A'])).toBe('A');
    expect(t.push(['A'])).toBeNull();
  });

  it('counts once the same picture is back when the phone is held by hand', () => {
    const s = new ScanStabilizer(2, 3);
    s.push(['A']);
    s.push(['A']);
    const held = () => {
      for (let i = 0; i < 6; i++) s.see(view(1, (i % 2) * 3));
    };
    held();
    expect(s.push(['A'])).toBeNull();
    see(s, hand, 3);
    held();
    expect(s.push(['A'])).toBe('A');
    expect(s.push(['A'])).toBeNull();
  });
});

describe('scanTallyLabel', () => {
  it('names the printing and the slab', () => {
    expect(scanTallyLabel('OP05-119')).toBe('OP05-119');
    expect(scanTallyLabel('OP05-119_p1')).toBe('OP05-119_p1');
    expect(scanTallyLabel('OP05-119', { company: 'PSA', grade: 10 })).toBe('OP05-119 · PSA 10');
    expect(scanTallyLabel('OP05-119', { company: 'BGS', grade: 9.5 })).toBe('OP05-119 · BGS 9.5');
    expect(scanTallyLabel('OP05-119', { company: 'Other', companyName: 'SGC', grade: 8 })).toBe('OP05-119 · SGC 8');
  });
});
