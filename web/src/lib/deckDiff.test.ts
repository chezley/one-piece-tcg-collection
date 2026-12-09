// Same cases as OnePieceTCG/OnePieceTCGTests/DeckDiffTests.swift.
import { describe, expect, it } from 'vitest';
import {
  applicableCopies,
  changeLabel,
  closestLists,
  deckDiff,
  listLabel,
  missingStaples,
  overlap,
  staples,
  STAPLE_SHARE,
  topLists,
} from './deckDiff';
import type { DeckCard } from './deckRules';
import type { TournamentEvent, TournamentStanding } from './tournaments';

const standing = (place: number, leader: string, cards?: Record<string, number>): TournamentStanding => ({
  place,
  player: `p${place}`,
  leader,
  cards,
});

const event = (id: string, date: string, standings: TournamentStanding[]): TournamentEvent => ({
  id,
  name: `Event ${id}`,
  date,
  kind: 'regional',
  country: null,
  format: 'OP17',
  players: 64,
  url: '',
  standings,
});

const red = (id: string, effect: string | null = null): DeckCard => ({ id, category: 'Character', colors: ['Red'], effect });
const LEADER: DeckCard = { id: 'L', category: 'Leader', colors: ['Red'] };

describe('overlap', () => {
  it('sums the smaller copy count of each card', () => {
    expect(overlap({ A: 4, B: 2, C: 1 }, { A: 3, B: 4, D: 4 })).toBe(5);
    expect(overlap({}, { A: 4 })).toBe(0);
  });
});

describe('closestLists', () => {
  const events = [
    event('new', '2026-11-20', [standing(1, 'L', { A: 4, B: 4 }), standing(2, 'X', { A: 4 }), standing(3, 'L')]),
    event('old', '2026-10-01', [standing(5, 'L', { A: 4, C: 4 }), standing(2, 'L', { A: 4, B: 4 })]),
  ];

  it('ranks the Leader’s lists by overlap, then newer event, then better placing', () => {
    const ranked = closestLists(events, 'L', { A: 4, C: 2 });
    expect(ranked.map((r) => [r.event.id, r.standing.place, r.overlap])).toEqual([
      ['old', 5, 6],
      ['new', 1, 4],
      ['old', 2, 4],
    ]);
  });

  it('skips other Leaders and placings without a list', () => {
    expect(closestLists(events, 'X', {}).map((r) => r.event.id)).toEqual(['new']);
    expect(closestLists(events, 'Z', { A: 4 })).toEqual([]);
  });
});

describe('deckDiff', () => {
  it('lists additions first, then cuts, biggest change first', () => {
    expect(deckDiff({ A: 4, B: 1, C: 3, D: 1 }, { A: 4, B: 3, E: 4, F: 2 })).toEqual([
      { id: 'E', delta: 4, ours: 0, theirs: 4 },
      { id: 'B', delta: 2, ours: 1, theirs: 3 },
      { id: 'F', delta: 2, ours: 0, theirs: 2 },
      { id: 'C', delta: -3, ours: 3, theirs: 0 },
      { id: 'D', delta: -1, ours: 1, theirs: 0 },
    ]);
  });

  it('is empty when the deck matches the list', () => {
    expect(deckDiff({ A: 4, B: 2 }, { B: 2, A: 4 })).toEqual([]);
  });
});

describe('staples', () => {
  const events = [
    event('e1', '2026-11-01', [
      standing(1, 'L', { A: 4, B: 2, C: 1 }),
      standing(2, 'L', { A: 4, B: 2 }),
      standing(3, 'L', { A: 3, B: 1, C: 1 }),
      standing(4, 'L', { A: 4, C: 1 }),
      standing(5, 'L', { A: 4, B: 3 }),
      standing(12, 'L', { Z: 4 }),
    ]),
  ];

  it('uses the top-8 lists when there are any', () => {
    expect(topLists(events, 'L')).toHaveLength(5);
  });

  it('finds cards in at least 80% of the top lists, with their usual copies', () => {
    expect(STAPLE_SHARE).toBe(0.8);
    expect(staples(events, 'L')).toEqual([
      { id: 'A', share: 1, copies: 4 }, // 19 copies over 5 lists
      { id: 'B', share: 0.8, copies: 2 }, // 8 over 4
    ]);
  });

  it('uses every list when the Leader has no top-8 list', () => {
    const late = [event('e', '2026-11-01', [standing(9, 'L', { Z: 4 }), standing(16, 'L', { Z: 2, Y: 1 })])];
    expect(staples(late, 'L')).toEqual([{ id: 'Z', share: 1, copies: 3 }]);
  });

  it('leaves out staples the deck already runs', () => {
    expect(missingStaples(events, 'L', { A: 1 }).map((s) => s.id)).toEqual(['B']);
    expect(missingStaples(events, 'L', { A: 4, B: 2 })).toEqual([]);
    expect(missingStaples(events, 'Q', {})).toEqual([]);
  });
});

describe('applicableCopies', () => {
  it('adds as many copies as the rules allow', () => {
    expect(applicableCopies({ id: 'A', delta: 3 }, red('A'), { A: 2 }, LEADER)).toBe(2);
    expect(applicableCopies({ id: 'A', delta: 2 }, red('A'), { A: 1, B: 48 }, LEADER)).toBe(1);
    expect(applicableCopies({ id: 'A', delta: 2 }, red('A'), { B: 50 }, LEADER)).toBe(0);
    expect(applicableCopies({ id: 'G', delta: 2 }, { id: 'G', category: 'Character', colors: ['Green'] }, {}, LEADER)).toBe(0);
    expect(applicableCopies({ id: 'Q', delta: 2 }, undefined, {}, LEADER)).toBe(0);
    expect(applicableCopies({ id: 'A', delta: 2 }, red('A'), {}, null)).toBe(0);
    const any = red('P', 'You may have any number of this card in your deck.');
    expect(applicableCopies({ id: 'P', delta: 6 }, any, { P: 4 }, LEADER)).toBe(6);
  });

  it('cuts up to the copies in the deck', () => {
    expect(applicableCopies({ id: 'A', delta: -3 }, red('A'), { A: 4 }, LEADER)).toBe(3);
    expect(applicableCopies({ id: 'A', delta: -3 }, undefined, { A: 2 }, LEADER)).toBe(2);
    expect(applicableCopies({ id: 'A', delta: -1 }, red('A'), {}, LEADER)).toBe(0);
  });
});

describe('labels', () => {
  it('formats changes with plus and minus signs', () => {
    expect(changeLabel(2, 'Nami')).toBe('+2 Nami');
    expect(changeLabel(-3, 'Zoro')).toBe('−3 Zoro');
  });

  it('names the list by event, placing and date', () => {
    const e = event('e', '2026-11-01', []);
    expect(listLabel({ event: e, standing: standing(1, 'L') })).toBe('Event e · 1st · 2026-11-01');
    expect(listLabel({ event: e, standing: standing(22, 'L') })).toBe('Event e · 22nd · 2026-11-01');
  });
});
