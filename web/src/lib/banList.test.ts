import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  BAN_LIST_EFFECTIVE,
  BAN_LIST_URL,
  BANNED_CARDS,
  BANNED_PAIRS,
  banRefusal,
  bansAddedBy,
  banViolations,
  DECK_FORMAT_NAMES,
  deckFormat,
  describeBan,
  describeRefusal,
  formatChangeRefusal,
  importFormat,
  importRefusal,
  isBanned,
} from './banList';

// Same cases as OnePieceTCGTests/BanListTests.swift.
describe('ban list', () => {
  it('knows banned cards', () => {
    expect(isBanned('OP06-116')).toBe(true);
    expect(isBanned('ST10-001')).toBe(true);
    expect(isBanned('OP01-001')).toBe(false);
  });

  it('accepts a deck without banned cards', () => {
    expect(banViolations('OP01-001', ['OP01-004', 'OP01-016'])).toEqual([]);
    expect(banViolations(null, [])).toEqual([]);
  });

  it('flags a banned Leader first, then banned cards by number', () => {
    expect(banViolations('ST10-001', ['OP06-116', 'OP03-040', 'OP01-004'])).toEqual([
      { kind: 'banned', id: 'ST10-001' },
      { kind: 'banned', id: 'OP03-040' },
      { kind: 'banned', id: 'OP06-116' },
    ]);
  });

  it('flags banned pairs, with either card as the Leader', () => {
    expect(banViolations('EB05-001', ['OP13-001'])).toEqual([{ kind: 'bannedPair', a: 'EB05-001', b: 'OP13-001' }]);
    expect(banViolations('OP11-040', ['OP11-067', 'OP08-069'])).toEqual([
      { kind: 'bannedPair', a: 'OP11-040', b: 'OP11-067' },
      { kind: 'bannedPair', a: 'OP11-040', b: 'OP08-069' },
    ]);
    expect(banViolations('OP01-001', ['OP07-115', 'EB04-058'])).toEqual([{ kind: 'bannedPair', a: 'EB04-058', b: 'OP07-115' }]);
    expect(banViolations('OP01-001', ['OP07-115'])).toEqual([]);
  });

  it('warns only about bans an addition newly breaks', () => {
    expect(bansAddedBy('OP06-116', 'OP01-001', [])).toEqual([{ kind: 'banned', id: 'OP06-116' }]);
    expect(bansAddedBy('OP06-116', 'OP01-001', ['OP06-116'])).toEqual([]);
    expect(bansAddedBy('OP11-067', 'OP11-040', [])).toEqual([{ kind: 'bannedPair', a: 'OP11-040', b: 'OP11-067' }]);
    expect(bansAddedBy('OP11-040', null, ['OP11-067', 'OP08-069'])).toHaveLength(2);
    expect(bansAddedBy('OP01-004', 'OP11-040', ['OP11-067'])).toEqual([]);
  });

  it('describes bans with card names', () => {
    expect(describeBan({ kind: 'banned', id: 'OP06-116' })).toBe("Reject (OP06-116) is banned and can't be played in official events.");
    const names: Record<string, string> = { 'EB05-001': 'Jewelry Bonney', 'OP13-001': 'Monkey.D.Luffy' };
    expect(describeBan({ kind: 'bannedPair', a: 'EB05-001', b: 'OP13-001' }, (id) => names[id])).toBe(
      "Jewelry Bonney (EB05-001) and Monkey.D.Luffy (OP13-001) are banned together and can't be in the same deck.",
    );
    expect(describeBan({ kind: 'bannedPair', a: 'X-1', b: 'X-2' })).toBe("X-1 and X-2 are banned together and can't be in the same deck.");
  });

  it('treats decks without a format as tournament decks', () => {
    expect(deckFormat({})).toBe('tournament');
    expect(deckFormat({ format: null })).toBe('tournament');
    expect(deckFormat({ format: 'tournament' })).toBe('tournament');
    expect(deckFormat({ format: 'casual' })).toBe('casual');
  });

  it('tournament decks refuse what the ban list forbids; casual decks allow it', () => {
    expect(banRefusal('tournament', 'OP06-116', 'OP01-001', [])).toEqual({ kind: 'banned', id: 'OP06-116' });
    expect(banRefusal('tournament', 'OP11-067', 'OP11-040', [])).toEqual({ kind: 'bannedPair', a: 'OP11-040', b: 'OP11-067' });
    expect(banRefusal('tournament', 'ST10-001', null, [])).toEqual({ kind: 'banned', id: 'ST10-001' });
    expect(banRefusal('tournament', 'OP01-004', 'OP01-001', [])).toBeNull();
    expect(banRefusal('casual', 'OP06-116', 'OP01-001', [])).toBeNull();
    expect(banRefusal('casual', 'ST10-001', null, [])).toBeNull();
  });

  it('explains a refusal', () => {
    expect(describeRefusal({ kind: 'banned', id: 'OP06-116' })).toBe(
      "Reject (OP06-116) is banned and can't be played in official events. Competitive decks follow the ban list: make it a Casual deck to play it anyway.",
    );
  });

  it('only lets a deck that breaks no ban become a tournament deck', () => {
    expect(formatChangeRefusal('casual', 'ST10-001', ['OP06-116'])).toBeNull();
    expect(formatChangeRefusal('tournament', 'OP01-001', ['OP01-004'])).toBeNull();
    expect(formatChangeRefusal('tournament', 'OP01-001', ['OP06-116'])).toBe(
      'This deck breaks the ban list (1 problem). Remove the banned cards before making it a Competitive deck.',
    );
    expect(formatChangeRefusal('tournament', 'ST10-001', ['OP06-116'])).toContain('(2 problems)');
  });

  it('imports lists that break the ban list as casual decks', () => {
    expect(importFormat('OP01-001', ['OP01-004'])).toBe('tournament');
    expect(importFormat('OP01-001', ['OP06-116'])).toBe('casual');
    expect(importFormat('EB05-001', ['OP13-001'])).toBe('casual');
  });

  it('lets a list be imported as either deck type unless it breaks the ban list', () => {
    expect(importRefusal('tournament', 'OP01-001', ['OP01-004'])).toBeNull();
    expect(importRefusal('casual', 'OP01-001', ['OP01-004'])).toBeNull();
    expect(importRefusal('casual', 'OP01-001', ['OP06-116'])).toBeNull();
    expect(importRefusal('tournament', 'OP01-001', ['OP06-116'])).toBe(
      'This list breaks the ban list (1 problem), so it can only be a Casual deck.',
    );
  });

  it('matches the iOS app (OnePieceTCG/OnePieceTCG/DeckBuilding/BanList.swift)', () => {
    const swift = readFileSync(
      fileURLToPath(new URL('../../../OnePieceTCG/OnePieceTCG/DeckBuilding/BanList.swift', import.meta.url)),
      'utf8',
    );
    expect(swift).toContain(`"${BAN_LIST_EFFECTIVE}"`);
    expect(swift).toContain(`"${BAN_LIST_URL}"`);
    for (const name of Object.values(DECK_FORMAT_NAMES)) expect(swift).toContain(`"${name}"`);
    for (const [id, name] of Object.entries(BANNED_CARDS)) expect(swift).toContain(`"${id}": "${name}"`);
    for (const [a, b] of BANNED_PAIRS) expect(swift).toContain(`("${a}", "${b}")`);
    const ids = [...swift.matchAll(/"([A-Z]+\d*-\d{3})"/g)].map((m) => m[1]);
    const known = new Set([...Object.keys(BANNED_CARDS), ...BANNED_PAIRS.flat()]);
    expect(ids.filter((id) => !known.has(id))).toEqual([]);
  });
});
