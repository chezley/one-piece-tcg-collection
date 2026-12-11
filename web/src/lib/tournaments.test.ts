// Same cases as OnePieceTCG/OnePieceTCGTests/TournamentsTests.swift.
import { describe, expect, it } from 'vitest';
import type { DeckCard } from './deckRules';
import {
  buildDeckImport,
  currentFormat,
  eventsInFormat,
  filterEvents,
  flagEmoji,
  groupOf,
  importedDeckName,
  listCount,
  placeLabel,
  recordLabel,
  sourceName,
  winnerOf,
  type TournamentEvent,
} from './tournaments';

const catalog: Record<string, DeckCard> = {
  L: { id: 'L', category: 'Leader', colors: ['Red'] },
  A: { id: 'A', category: 'Character', colors: ['Red'] },
  B: { id: 'B', category: 'Event', colors: ['Red', 'Green'] },
  BLUE: { id: 'BLUE', category: 'Character', colors: ['Blue'] },
  NOTLEADER: { id: 'NOTLEADER', category: 'Character', colors: ['Red'] },
  ANY: { id: 'ANY', category: 'Character', colors: ['Red'], effect: 'You may have any number of this card in your deck.' },
};
const lookup = (id: string) => catalog[id];
const names: Record<string, string> = { L: 'Monkey.D.Luffy' };

const sofia: TournamentEvent = {
  id: 'lo-447',
  name: 'Treasure Cup Sofia',
  date: '2026-07-26',
  kind: 'treasure',
  country: 'BG',
  format: 'OP16',
  players: 253,
  url: 'https://example.com/447',
  standings: [
    { place: 2, player: 'Klimczur', leader: 'L' },
    { place: 1, player: 'Gabi313', leader: 'L', cards: { A: 4, B: 2 } },
  ],
};
const chinoize: TournamentEvent = {
  ...sofia,
  id: 'lp-1',
  name: 'ChinoizeCup #142 MONDAY',
  kind: 'chinoize',
  country: null,
  format: 'OP18',
  standings: [{ place: 1, player: 'mirkosp95', leader: 'OTHER', record: { wins: 7, losses: 0, ties: 0 } }],
};
const online: TournamentEvent = { ...chinoize, id: 'lp-2', name: 'Big Online Open', kind: 'online', standings: [] };
const events = [sofia, chinoize, online];

describe('placeLabel', () => {
  it('uses English ordinals', () => {
    expect([1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 101, 111].map(placeLabel)).toEqual([
      '1st', '2nd', '3rd', '4th', '11th', '12th', '13th', '21st', '22nd', '23rd', '101st', '111th',
    ]);
  });
});

describe('flagEmoji', () => {
  it('turns a country code into a flag', () => {
    expect(flagEmoji('BG')).toBe('🇧🇬');
    expect(flagEmoji('us')).toBe('🇺🇸');
    expect(flagEmoji(null)).toBe('');
    expect(flagEmoji('EUR')).toBe('');
  });
});

describe('recordLabel', () => {
  it('shows ties only when there are some', () => {
    expect(recordLabel({ wins: 5, losses: 1, ties: 0 })).toBe('5-1');
    expect(recordLabel({ wins: 4, losses: 2, ties: 1 })).toBe('4-2-1');
  });
});

describe('groupOf', () => {
  it('puts Bandai events under official and qualifiers with ChinoizeCups', () => {
    expect(['worlds', 'championship', 'regional', 'treasure'].map(groupOf)).toEqual(['official', 'official', 'official', 'official']);
    expect(groupOf('qualifier')).toBe('chinoize');
    expect(groupOf('chinoize')).toBe('chinoize');
    expect(groupOf('online')).toBe('online');
    expect(groupOf('community')).toBe('online');
  });
});

describe('sourceName', () => {
  it('names the site an event comes from', () => {
    expect(sourceName('https://onepiece.limitlesstcg.com/tournaments/447')).toBe('Limitless TCG');
    expect(sourceName('https://play.limitlesstcg.com/tournament/abc/standings')).toBe('Limitless TCG');
    expect(sourceName("https://www.optcg.gg/deck-lists/tournaments/X3%20Invitational")).toBe('OPTCG.GG');
    expect(sourceName('https://d.bandai-tcg-plus.com/opja/tournament/single/01M8')).toBe('Bandai TCG+');
    expect(sourceName('https://www.example.com/results')).toBe('example.com');
    expect(sourceName('not a url')).toBe('');
  });
});

describe('winnerOf / listCount', () => {
  it('finds first place and counts full lists', () => {
    expect(winnerOf(sofia)?.player).toBe('Gabi313');
    expect(winnerOf(online)).toBeNull();
    expect(listCount(sofia)).toBe(1);
    expect(listCount(chinoize)).toBe(0);
  });
});

describe('filterEvents', () => {
  const name = (id: string) => names[id];
  it('filters by group', () => {
    expect(filterEvents(events, 'all', '').map((e) => e.id)).toEqual(['lo-447', 'lp-1', 'lp-2']);
    expect(filterEvents(events, 'official', '').map((e) => e.id)).toEqual(['lo-447']);
    expect(filterEvents(events, 'chinoize', '').map((e) => e.id)).toEqual(['lp-1']);
    expect(filterEvents(events, 'online', '').map((e) => e.id)).toEqual(['lp-2']);
  });
  it('matches every word against event, country, set, players and Leaders', () => {
    expect(filterEvents(events, 'all', 'sofia', name).map((e) => e.id)).toEqual(['lo-447']);
    expect(filterEvents(events, 'all', 'BG', name).map((e) => e.id)).toEqual(['lo-447']);
    expect(filterEvents(events, 'all', 'op18', name).map((e) => e.id)).toEqual(['lp-1', 'lp-2']);
    expect(filterEvents(events, 'all', 'MIRKO', name).map((e) => e.id)).toEqual(['lp-1']);
    expect(filterEvents(events, 'all', 'luffy treasure', name).map((e) => e.id)).toEqual(['lo-447']);
    expect(filterEvents(events, 'all', 'luffy chinoize', name)).toEqual([]);
  });
});

describe('currentFormat / eventsInFormat', () => {
  const ev = (id: string, format: string | null): TournamentEvent => ({ ...sofia, id, format });
  it('picks the newest OP set, .5 sets included', () => {
    expect(currentFormat(events)).toBe('OP18');
    expect(currentFormat([ev('a', 'OP17'), ev('b', 'op17.5'), ev('c', null), ev('d', 'EB99')])).toBe('OP17.5');
    expect(currentFormat([ev('a', 'OP9'), ev('b', 'OP10')])).toBe('OP10');
    expect(currentFormat([ev('a', null)])).toBeNull();
    expect(currentFormat([])).toBeNull();
  });
  it('keeps only events of that format', () => {
    expect(eventsInFormat(events, 'OP18').map((e) => e.id)).toEqual(['lp-1', 'lp-2']);
    expect(eventsInFormat([ev('a', 'op18'), ev('b', null)], 'OP18').map((e) => e.id)).toEqual(['a']);
    expect(eventsInFormat(events, null).map((e) => e.id)).toEqual(['lo-447', 'lp-1', 'lp-2']);
  });
});

describe('buildDeckImport', () => {
  it('copies a legal list', () => {
    expect(buildDeckImport(sofia.standings[1], lookup)).toEqual({ leaderId: 'L', cards: { A: 4, B: 2 }, skipped: {} });
  });
  it('needs a list and a known Leader', () => {
    expect(buildDeckImport(sofia.standings[0], lookup)).toBeNull();
    expect(buildDeckImport({ place: 1, player: 'x', leader: 'MISSING', cards: { A: 1 } }, lookup)).toBeNull();
    expect(buildDeckImport({ place: 1, player: 'x', leader: 'NOTLEADER', cards: { A: 1 } }, lookup)).toBeNull();
  });
  it('skips unknown cards, off-color cards and copies over the limits', () => {
    const result = buildDeckImport({ place: 1, player: 'x', leader: 'L', cards: { A: 6, BLUE: 2, GONE: 3, L: 1 } }, lookup);
    expect(result).toEqual({ leaderId: 'L', cards: { A: 4 }, skipped: { A: 2, BLUE: 2, GONE: 3, L: 1 } });
  });
  it('keeps more than 4 copies of "any number" cards', () => {
    expect(buildDeckImport({ place: 1, player: 'x', leader: 'L', cards: { ANY: 9, A: 4 } }, lookup)).toEqual({
      leaderId: 'L',
      cards: { A: 4, ANY: 9 },
      skipped: {},
    });
  });
  it('stops at 50 cards', () => {
    const many: Record<string, DeckCard> = { L: catalog.L };
    const cards: Record<string, number> = {};
    for (let i = 0; i < 14; i++) {
      const id = `C${String(i).padStart(2, '0')}`;
      many[id] = { id, category: 'Character', colors: ['Red'] };
      cards[id] = 4; // 56 copies
    }
    const result = buildDeckImport({ place: 1, player: 'x', leader: 'L', cards }, (id) => many[id]);
    expect(Object.values(result!.cards).reduce((a, b) => a + b, 0)).toBe(50);
    expect(result!.cards.C12).toBe(2);
    expect(result!.skipped).toEqual({ C12: 2, C13: 4 });
  });
});

describe('importedDeckName', () => {
  it('names the Leader, place and event', () => {
    expect(importedDeckName(sofia, sofia.standings[1], 'Monkey.D.Luffy')).toBe('Monkey.D.Luffy · 1st Treasure Cup Sofia');
  });
});
