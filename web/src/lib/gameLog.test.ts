// Same cases as OnePieceTCG/OnePieceTCGTests/GameLogTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/GameLogTest.kt.
import { describe, expect, it } from 'vitest';
import {
  addDays,
  deckChoiceLabel,
  loggableDecks,
  filterGames,
  gameRecord,
  lastLogged,
  MAX_NOTE_LENGTH,
  myMatchups,
  normalizeGame,
  parseGames,
  rangeStart,
  sortGames,
  verdict,
  type LoggedGame,
} from './gameLog';
import { EMPTY_PLAY_RATES, type PlayRateDataset } from './types';

function game(id: string, change: Partial<LoggedGame> = {}): LoggedGame {
  return {
    id,
    date: '2026-12-01',
    leaderId: 'OP01-001',
    opponentId: 'OP02-001',
    won: true,
    wentFirst: true,
    venue: 'locals',
    loggedAt: '2026-12-01T10:00:00.000Z',
    ...change,
  };
}

describe('parseGames', () => {
  it('keeps valid games, newest first', () => {
    const games = parseGames([game('a', { date: '2026-11-01' }), game('b', { date: '2026-12-02' })]);
    expect(games?.map((g) => g.id)).toEqual(['b', 'a']);
  });

  it('rejects the whole list when one game has the wrong shape', () => {
    expect(parseGames([game('a'), { ...game('b'), won: 'yes' }])).toBeNull();
    expect(parseGames([{ ...game('a'), date: '1 Dec 2026' }])).toBeNull();
    expect(parseGames([{ ...game('a'), opponentId: '' }])).toBeNull();
    expect(parseGames([{ ...game('a'), note: 5 }])).toBeNull();
    expect(parseGames({ a: game('a') })).toBeNull();
    expect(parseGames(null)).toBeNull();
  });

  it('accepts null for the optional fields', () => {
    const games = parseGames([{ ...game('a'), deckId: null, note: null, friendId: null }]);
    expect(games).toEqual([game('a')]);
  });

  it('keeps the friend a game was against, and rejects one of the wrong type', () => {
    expect(parseGames([game('a', { friendId: 'user-2' })])?.[0].friendId).toBe('user-2');
    expect(parseGames([{ ...game('a'), friendId: '' }])?.[0]).toEqual(game('a'));
    expect(parseGames([{ ...game('a'), friendId: 7 }])).toBeNull();
  });

  it('keeps the first of two games with the same ID', () => {
    expect(parseGames([game('a', { won: true }), game('a', { won: false })])).toEqual([game('a', { won: true })]);
  });

  it('reads an unknown venue as other', () => {
    expect(parseGames([{ ...game('a'), venue: 'worlds' }])?.[0].venue).toBe('other');
  });
});

describe('normalizeGame', () => {
  it('drops empty notes and decks, trims and cuts long notes, drops unknown fields', () => {
    expect(normalizeGame({ ...game('a'), deckId: '', note: '   ' })).toEqual(game('a'));
    expect(normalizeGame({ ...game('a'), note: '  close one ' }).note).toBe('close one');
    expect(normalizeGame({ ...game('a'), note: 'x'.repeat(600) }).note).toHaveLength(MAX_NOTE_LENGTH);
    expect(Object.keys(normalizeGame({ ...game('a'), extra: 1 } as LoggedGame))).not.toContain('extra');
  });
});

describe('sortGames', () => {
  it('orders by date, then logged time, then ID', () => {
    const sorted = sortGames([
      game('c', { date: '2026-12-01', loggedAt: '2026-12-01T09:00:00.000Z' }),
      game('b', { date: '2026-12-01', loggedAt: '2026-12-01T11:00:00.000Z' }),
      game('a', { date: '2026-12-01', loggedAt: '2026-12-01T09:00:00.000Z' }),
      game('d', { date: '2026-12-03' }),
    ]);
    expect(sorted.map((g) => g.id)).toEqual(['d', 'b', 'a', 'c']);
  });
});

describe('filterGames', () => {
  const games = [
    game('a', { deckId: 'd1', date: '2026-11-30' }),
    game('b', { deckId: 'd2', date: '2026-12-01' }),
    game('c', { date: '2026-12-05' }),
  ];

  it('filters by deck and by date range, both ends included', () => {
    expect(filterGames(games, { deckId: 'd1' }).map((g) => g.id)).toEqual(['a']);
    expect(filterGames(games, { from: '2026-12-01' }).map((g) => g.id)).toEqual(['b', 'c']);
    expect(filterGames(games, { to: '2026-12-01' }).map((g) => g.id)).toEqual(['a', 'b']);
    expect(filterGames(games, { from: '2026-12-01', to: '2026-12-01' }).map((g) => g.id)).toEqual(['b']);
    expect(filterGames(games, { deckId: null, from: null, to: null })).toHaveLength(3);
  });
});

describe('date ranges', () => {
  it('adds days across months and years', () => {
    expect(addDays('2026-12-14', -29)).toBe('2026-11-15');
    expect(addDays('2026-01-01', -1)).toBe('2025-12-31');
    expect(addDays('2024-02-28', 1)).toBe('2024-02-29');
  });

  it('starts each range on the right day', () => {
    expect(rangeStart('all', '2026-12-14')).toBeNull();
    expect(rangeStart('30d', '2026-12-14')).toBe('2026-11-15');
    expect(rangeStart('90d', '2026-12-14')).toBe('2026-09-16');
    expect(rangeStart('set', '2026-12-14', '2026-11-16')).toBe('2026-11-16');
    expect(rangeStart('set', '2026-12-14', '')).toBeNull();
    expect(rangeStart('set', '2026-12-14', null)).toBeNull();
  });
});

describe('gameRecord', () => {
  it('counts wins overall and by turn order', () => {
    const r = gameRecord([
      game('a', { won: true, wentFirst: true }),
      game('b', { won: false, wentFirst: true }),
      game('c', { won: true, wentFirst: false }),
    ]);
    expect(r.overall).toEqual({ games: 3, wins: 2, winRate: 2 / 3 });
    expect(r.first).toEqual({ games: 2, wins: 1, winRate: 0.5 });
    expect(r.second).toEqual({ games: 1, wins: 1, winRate: 1 });
  });

  it('has no win rate without games', () => {
    expect(gameRecord([]).overall).toEqual({ games: 0, wins: 0, winRate: null });
  });
});

describe('verdict', () => {
  const meta = { games: 100, wins: 50, winRate: 0.5 };
  const mine = (games: number, wins: number) => ({ games, wins, winRate: games ? wins / games : null });

  it('compares once both samples are big enough', () => {
    expect(verdict(mine(10, 6), meta)).toBe('better'); // +10 points exactly
    expect(verdict(mine(10, 4), meta)).toBe('worse');
    expect(verdict(mine(10, 5), meta)).toBe('even');
    expect(verdict(mine(20, 11), meta)).toBe('even'); // +5 points
  });

  it('says nothing about small samples or missing meta data', () => {
    expect(verdict(mine(2, 2), meta)).toBeNull();
    expect(verdict(mine(10, 10), { games: 9, wins: 0, winRate: 0 })).toBeNull();
    expect(verdict(mine(10, 10), null)).toBeNull();
    expect(verdict(mine(0, 0), meta)).toBeNull();
  });
});

describe('myMatchups', () => {
  const ds: PlayRateDataset = {
    ...EMPTY_PLAY_RATES,
    matchups: {
      'OP01-001': {
        'OP02-001': { games: 40, wins: 20 },
        'OP03-001': { games: 5, wins: 1 },
      },
    },
  };

  it('groups by own and opposing Leader, most games first, with the meta next to it', () => {
    const rows = myMatchups(
      [
        game('a', { opponentId: 'OP02-001', won: true }),
        game('b', { opponentId: 'OP02-001', won: true }),
        game('c', { opponentId: 'OP02-001', won: true, wentFirst: false }),
        game('d', { opponentId: 'OP03-001', won: false }),
        game('e', { leaderId: 'OP05-001', opponentId: 'OP02-001', won: false }),
      ],
      ds,
    );
    expect(rows.map((r) => `${r.leaderId}>${r.opponentId}`)).toEqual(['OP01-001>OP02-001', 'OP01-001>OP03-001', 'OP05-001>OP02-001']);
    expect(rows[0].overall).toEqual({ games: 3, wins: 3, winRate: 1 });
    expect(rows[0].second).toEqual({ games: 1, wins: 1, winRate: 1 });
    expect(rows[0].meta).toEqual({ games: 40, wins: 20, winRate: 0.5 });
    expect(rows[0].verdict).toBe('better');
    expect(rows[1].meta).toEqual({ games: 5, wins: 1, winRate: 0.2 });
    expect(rows[1].verdict).toBeNull(); // one game, and only 5 meta games
    expect(rows[2].meta).toBeNull();
    expect(rows[2].verdict).toBeNull();
  });

  it('is empty without games', () => {
    expect(myMatchups([], ds)).toEqual([]);
  });
});

describe('lastLogged', () => {
  it('finds the game logged last, whatever its date', () => {
    const games = [
      game('a', { date: '2026-12-05', loggedAt: '2026-12-05T10:00:00.000Z' }),
      game('b', { date: '2026-11-01', loggedAt: '2026-12-06T10:00:00.000Z' }),
    ];
    expect(lastLogged(games)?.id).toBe('b');
    expect(lastLogged([])).toBeNull();
  });
});

describe('decks in Log a game', () => {
  const cards = (n: number) => ({ 'OP01-016': n - 4, 'OP01-025': 4 });
  const deck = (id: string, change: Record<string, unknown> = {}) => ({ id, name: id, leaderId: 'OP01-001' as string | null, cards: cards(50), ...change });

  it('offers only complete decks: a Leader and 50 cards', () => {
    const decks = [deck('full'), deck('short', { cards: cards(49) }), deck('over', { cards: cards(51) }), deck('noLeader', { leaderId: null })];
    expect(loggableDecks(decks).map((d) => d.id)).toEqual(['full']);
  });

  it('says whether a deck is Competitive or Casual', () => {
    expect(deckChoiceLabel({ name: 'Red Zoro' })).toBe('Red Zoro (Competitive)');
    expect(deckChoiceLabel({ name: 'Red Zoro', format: 'tournament' })).toBe('Red Zoro (Competitive)');
    expect(deckChoiceLabel({ name: 'Fun Uta', format: 'casual' })).toBe('Fun Uta (Casual)');
  });
});
