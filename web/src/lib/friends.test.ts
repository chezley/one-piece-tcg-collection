// Same cases as OnePieceTCG/OnePieceTCGTests/FriendsTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/FriendsTest.kt.
import { describe, expect, it } from 'vitest';
import {
  CODE_ALPHABET,
  formatFriendCode,
  friendErrorMessage,
  friendName,
  gamesAgainst,
  headToHead,
  inviteLink,
  matchGames,
  parseFriendCode,
  scoreLine,
  type FriendGame,
} from './friends';
import type { LoggedGame } from './gameLog';
import { CODE_ALPHABET as SERVER_ALPHABET, CODE_LENGTH as SERVER_LENGTH, MAX_NAME_LENGTH } from '../../worker/friends';
import { CODE_LENGTH, MAX_FRIEND_NAME } from './friends';

function mine(id: string, change: Partial<LoggedGame> = {}): LoggedGame {
  return {
    id,
    date: '2026-12-01',
    leaderId: 'OP01-001',
    opponentId: 'OP02-001',
    friendId: 'friend',
    won: true,
    wentFirst: true,
    venue: 'locals',
    loggedAt: '2026-12-01T10:00:00.000Z',
    ...change,
  };
}

/** The friend's log of the same game as mine(): their Leader OP02-001, they lost, went second. */
function theirs(id: string, change: Partial<FriendGame> = {}): FriendGame {
  return {
    id,
    date: '2026-12-01',
    leaderId: 'OP02-001',
    opponentId: 'OP01-001',
    won: false,
    wentFirst: false,
    loggedAt: '2026-12-01T10:05:00.000Z',
    ...change,
  };
}

describe('friend codes', () => {
  it('matches the server', () => {
    expect(CODE_ALPHABET).toBe(SERVER_ALPHABET);
    expect(CODE_LENGTH).toBe(SERVER_LENGTH);
    expect(MAX_FRIEND_NAME).toBe(MAX_NAME_LENGTH);
  });

  it('reads a code typed in any case, with spaces or a dash', () => {
    expect(parseFriendCode('K7QM2XPA')).toBe('K7QM2XPA');
    expect(parseFriendCode(' k7qm-2xpa ')).toBe('K7QM2XPA');
    expect(parseFriendCode('k7qm 2xpa')).toBe('K7QM2XPA');
  });

  it('reads the code in an invite link', () => {
    expect(parseFriendCode('https://logposedeck.com/#/games?friend=K7QM2XPA')).toBe('K7QM2XPA');
    expect(parseFriendCode('https://logposedeck.com/friend/K7QM2XPA')).toBe('K7QM2XPA');
    expect(parseFriendCode('https://optcg-develop.chezley-1997.workers.dev/friend/k7qm-2xpa/')).toBe('K7QM2XPA');
    expect(parseFriendCode(inviteLink('K7QM2XPA'))).toBe('K7QM2XPA');
  });

  it('rejects wrong lengths and look-alike characters', () => {
    expect(parseFriendCode('K7QM2XP')).toBeNull();
    expect(parseFriendCode('K7QM2XPAB')).toBeNull();
    expect(parseFriendCode('K7QM2XP0')).toBeNull();
    expect(parseFriendCode('K7QM2XPI')).toBeNull();
    expect(parseFriendCode('')).toBeNull();
    expect(parseFriendCode('https://logposedeck.com/#/games')).toBeNull();
    expect(parseFriendCode('https://logposedeck.com/scan')).toBeNull();
    expect(parseFriendCode('https://logposedeck.com/friend/')).toBeNull();
    expect(parseFriendCode('https://example.com/K7QM2XPA')).toBeNull();
  });

  it('formats a code in two halves', () => {
    expect(formatFriendCode('K7QM2XPA')).toBe('K7QM-2XPA');
    expect(formatFriendCode('ABC')).toBe('ABC');
  });

  it('makes invite links to My games', () => {
    expect(inviteLink('K7QM2XPA')).toBe('https://logposedeck.com/friend/K7QM2XPA');
    expect(inviteLink('K7QM2XPA', 'https://example.dev')).toBe('https://example.dev/friend/K7QM2XPA');
  });
});

describe('names and errors', () => {
  it('names a friend without a name', () => {
    expect(friendName({ name: 'Nami' })).toBe('Nami');
    expect(friendName({ name: '  ' })).toBe('Unnamed friend');
    expect(friendName({ name: null })).toBe('Unnamed friend');
    expect(friendName(null)).toBe('Unnamed friend');
  });

  it('explains error codes', () => {
    expect(friendErrorMessage('self')).toBe('That’s your own friend code.');
    expect(friendErrorMessage('not_a_friend_code')).toBe('That QR code isn’t a friend code. Scan the code in your friend’s Add friend screen.');
    expect(friendErrorMessage('whatever')).toBe('That didn’t work. Please try again.');
  });
});

describe('gamesAgainst', () => {
  it('keeps only games against that friend', () => {
    const games = [mine('a'), mine('b', { friendId: 'other' }), mine('c', { friendId: undefined })];
    expect(gamesAgainst(games, 'friend').map((g) => g.id)).toEqual(['a']);
  });
});

describe('matchGames', () => {
  it('counts a game both players logged once, from my side', () => {
    expect(matchGames([mine('a')], [theirs('x')])).toEqual([
      { date: '2026-12-01', leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: true, loggedAt: '2026-12-01T10:00:00.000Z', source: 'both', disputed: false },
    ]);
  });

  it('turns a game only the friend logged round to my side', () => {
    expect(matchGames([], [theirs('x', { won: true, wentFirst: true })])).toEqual([
      { date: '2026-12-01', leaderId: 'OP01-001', opponentId: 'OP02-001', won: false, wentFirst: false, loggedAt: '2026-12-01T10:05:00.000Z', source: 'theirs', disputed: false },
    ]);
  });

  it('keeps games only I logged', () => {
    expect(matchGames([mine('a')], []).map((g) => g.source)).toEqual(['mine']);
  });

  it('does not match games on other days or with other Leaders', () => {
    const out = matchGames([mine('a')], [theirs('x', { date: '2026-12-02' }), theirs('y', { leaderId: 'OP03-001' })]);
    expect(out.map((g) => g.source).sort()).toEqual(['mine', 'theirs', 'theirs']);
  });

  it('pairs several games of one day in the order they were logged', () => {
    const out = matchGames(
      [mine('a', { won: true, loggedAt: '2026-12-01T10:00:00.000Z' }), mine('b', { won: false, loggedAt: '2026-12-01T11:00:00.000Z' })],
      [theirs('x', { won: false, loggedAt: '2026-12-01T10:30:00.000Z' }), theirs('y', { won: true, loggedAt: '2026-12-01T11:30:00.000Z' })],
    );
    expect(out.map((g) => [g.won, g.source, g.disputed])).toEqual([[false, 'both', false], [true, 'both', false]]);
  });

  it('marks a game disputed when both logged the same result', () => {
    expect(matchGames([mine('a', { won: true })], [theirs('x', { won: true })])[0].disputed).toBe(true);
    expect(matchGames([mine('a', { won: false })], [theirs('x', { won: false })])[0].disputed).toBe(true);
  });

  it('lists newest first', () => {
    const out = matchGames([mine('a', { date: '2026-11-01' }), mine('b', { date: '2026-12-03' })], [theirs('x', { date: '2026-11-15' })]);
    expect(out.map((g) => g.date)).toEqual(['2026-12-03', '2026-11-15', '2026-11-01']);
  });
});

describe('headToHead', () => {
  it('scores overall and per Leader matchup, most games first, leaving out disputed games', () => {
    const games = matchGames(
      [
        mine('a', { won: true }),
        mine('b', { won: false, loggedAt: '2026-12-01T12:00:00.000Z' }),
        mine('c', { leaderId: 'OP05-001', won: true, date: '2026-12-02' }),
        mine('d', { won: true, date: '2026-12-03' }),
      ],
      [theirs('x', { won: true, date: '2026-12-03' })],
    );
    const h = headToHead(games);
    expect(h.overall).toEqual({ games: 3, wins: 2, winRate: 2 / 3 });
    expect(h.disputed).toBe(1);
    expect(h.matchups).toEqual([
      { leaderId: 'OP01-001', opponentId: 'OP02-001', record: { games: 2, wins: 1, winRate: 0.5 } },
      { leaderId: 'OP05-001', opponentId: 'OP02-001', record: { games: 1, wins: 1, winRate: 1 } },
    ]);
  });

  it('is empty without games', () => {
    expect(headToHead([])).toEqual({ overall: { games: 0, wins: 0, winRate: null }, disputed: 0, matchups: [] });
  });

  it('writes the score as my wins, then theirs', () => {
    expect(scoreLine({ games: 4, wins: 3, winRate: 0.75 })).toBe('3–1');
  });
});
