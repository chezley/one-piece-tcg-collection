import { describe, expect, it } from 'vitest';
import { NotABackupError, parseBackup } from './backup';

// Same fixture as OnePieceTCGTests/BackupTests.swift (websiteBackup).
const websiteBackup = {
  app: 'one-piece-tcg',
  version: '1.0.0',
  exportedAt: '2026-11-30T17:31:36.123Z',
  collection: [
    { cardId: 'OP01-016', condition: 'Near Mint', quantity: 2, dateAdded: '2026-11-01T10:00:00.000Z' },
    { cardId: 'OP01-016', condition: 'Damaged', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
    { cardId: 'NOT-A-CARD', condition: 'Near Mint', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
  ],
  decks: [
    {
      id: 'lq2x9k-abc123',
      name: 'Zoro',
      leaderId: 'OP01-001',
      cards: { 'OP01-016': 4, 'OP01-025': 2, 'NOT-A-CARD': 1 },
      art: { 'OP01-001': 'OP01-001_p1', 'OP01-025': 'OP01-025_p1' },
      createdAt: '2026-11-03T10:00:00.000Z',
      updatedAt: '2026-11-04T10:00:00Z',
    },
  ],
};

const text = (v: unknown) => JSON.stringify(v);
const withDeck = (patch: Record<string, unknown>) => ({ ...websiteBackup, decks: [{ ...websiteBackup.decks[0], ...patch }] });
const withEntry = (patch: Record<string, unknown>) => ({ ...websiteBackup, collection: [{ ...websiteBackup.collection[0], ...patch }] });

describe('parseBackup', () => {
  it('reads a backup the website or the apps exported', () => {
    const backup = parseBackup(text(websiteBackup));
    expect(backup.collection).toHaveLength(3);
    expect(backup.decks).toEqual(websiteBackup.decks);
  });

  it('round-trips an export', () => {
    const backup = parseBackup(text(websiteBackup));
    expect(parseBackup(text(backup))).toEqual(backup);
  });

  it('accepts decks without a leader or alternate art', () => {
    const { art: _art, ...noArt } = websiteBackup.decks[0];
    const backup = parseBackup(text({ ...websiteBackup, decks: [{ ...noArt, leaderId: null }] }));
    expect(backup.decks[0].leaderId).toBeNull();
    expect(backup.decks[0].art).toBeUndefined();
  });

  // Same cases as BackupTests.testDeckFormat* (OnePieceTCGTests/BackupTests.swift).
  it('keeps casual decks; anything else is a tournament deck', () => {
    expect(parseBackup(text(withDeck({ format: 'casual' }))).decks[0].format).toBe('casual');
    expect(parseBackup(text(withDeck({ format: 'tournament' }))).decks[0].format).toBeUndefined();
    expect(parseBackup(text(withDeck({ format: 'something new' }))).decks[0].format).toBeUndefined();
    expect(parseBackup(text(websiteBackup)).decks[0].format).toBeUndefined();
    expect(() => parseBackup(text(withDeck({ format: 1 })))).toThrow(NotABackupError);
  });

  it('keeps mixed arts (copies per alt art)', () => {
    const artCopies = { 'OP01-016_p1': 1, 'OP01-016_p2': 1 };
    const backup = parseBackup(text(withDeck({ artCopies })));
    expect(backup.decks[0].artCopies).toEqual(artCopies);
    expect(parseBackup(text(backup))).toEqual(backup);
    // Zero entries are dropped; a deck with none has no artCopies.
    expect(parseBackup(text(withDeck({ artCopies: { 'OP01-016_p1': 0 } }))).decks[0].artCopies).toBeUndefined();
    expect(() => parseBackup(text(withDeck({ artCopies: { 'OP01-016_p1': '1' } })))).toThrow(NotABackupError);
  });

  it('rejects files that are not backups', () => {
    for (const bad of ['not json', 'null', '[]', text({ ...websiteBackup, app: 'something-else' }), text({ ...websiteBackup, decks: {} })]) {
      expect(() => parseBackup(bad)).toThrow(NotABackupError);
    }
  });

  it('rejects the whole file when a deck has the wrong shape', () => {
    for (const patch of [
      { cards: null },
      { cards: { 'OP01-016': '4' } },
      { cards: { 'OP01-016': 2.5 } },
      { name: 42 },
      { id: undefined },
      { leaderId: 7 },
      { art: { 'OP01-001': 1 } },
      { updatedAt: null },
    ]) {
      expect(() => parseBackup(text(withDeck(patch))), JSON.stringify(patch)).toThrow(NotABackupError);
    }
    expect(() => parseBackup(text({ ...websiteBackup, decks: [null] }))).toThrow(NotABackupError);
  });

  it('rejects the whole file when a collection entry has the wrong shape', () => {
    for (const patch of [{ cardId: 1 }, { quantity: '2' }, { quantity: 1.5 }, { condition: null }, { dateAdded: undefined }]) {
      expect(() => parseBackup(text(withEntry(patch))), JSON.stringify(patch)).toThrow(NotABackupError);
    }
  });

  it('skips collection entries the apps skip', () => {
    const backup = parseBackup(
      text({
        ...websiteBackup,
        collection: [
          ...websiteBackup.collection,
          { cardId: 'OP01-025', condition: 'Near Mint', quantity: 0, dateAdded: '2026-11-02T10:00:00.000Z' },
          { cardId: 'OP01-025', condition: 'Mint-ish', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
        ],
      }),
    );
    expect(backup.collection.map((o) => `${o.cardId}|${o.condition}`)).toEqual([
      'OP01-016|Near Mint',
      'OP01-016|Damaged',
      'NOT-A-CARD|Near Mint',
    ]);
  });

  it('keeps the printing of alternate-art copies', () => {
    const backup = parseBackup(
      text({
        ...websiteBackup,
        collection: [
          { cardId: 'OP01-016', condition: 'Near Mint', printing: 'OP01-016_p1', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
          // Standard art spelled out, a printing of another card, and null: all standard art.
          { cardId: 'OP01-016', condition: 'Damaged', printing: 'OP01-016', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
          { cardId: 'OP01-016', condition: 'Lightly Played', printing: 'OP01-025_p1', quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
          { cardId: 'OP01-016', condition: 'Heavily Played', printing: null, quantity: 1, dateAdded: '2026-11-02T10:00:00.000Z' },
        ],
      }),
    );
    expect(backup.collection.map((o) => o.printing ?? '-')).toEqual(['OP01-016_p1', '-', '-', '-']);
    expect(parseBackup(text(backup))).toEqual(backup);
    expect(() => parseBackup(text(withEntry({ printing: 1 })))).toThrow(NotABackupError);
  });

  it('keeps the binder art, dropping picks that are not an alt art of their card', () => {
    expect(parseBackup(text(websiteBackup)).binderArt).toBeUndefined();
    const backup = parseBackup(
      text({ ...websiteBackup, binderArt: { 'OP01-016': 'OP01-016_p1', 'OP01-025': 'OP01-025', 'OP01-001': 'OP01-002_p1' } }),
    );
    expect(backup.binderArt).toEqual({ 'OP01-016': 'OP01-016_p1' });
    expect(parseBackup(text(backup))).toEqual(backup);
    expect(parseBackup(text({ ...websiteBackup, binderArt: null })).binderArt).toBeUndefined();
    expect(parseBackup(text({ ...websiteBackup, binderArt: {} })).binderArt).toBeUndefined();
    expect(() => parseBackup(text({ ...websiteBackup, binderArt: { 'OP01-016': 1 } }))).toThrow(NotABackupError);
    expect(() => parseBackup(text({ ...websiteBackup, binderArt: ['OP01-016_p1'] }))).toThrow(NotABackupError);
  });

  it('keeps logged games, and fails the file when one has the wrong shape', () => {
    const game = { id: 'g1', date: '2026-12-01', leaderId: 'OP01-001', opponentId: 'OP02-001', won: true, wentFirst: true, venue: 'optcgsim', loggedAt: '2026-12-01T10:00:00.000Z' };
    expect(parseBackup(text(websiteBackup)).games).toBeUndefined();
    const backup = parseBackup(text({ ...websiteBackup, games: [game, { ...game, id: 'g2', venue: 'worlds', note: ' close ' }] }));
    expect(backup.games).toEqual([game, { ...game, id: 'g2', venue: 'other', note: 'close' }]);
    expect(parseBackup(text(backup))).toEqual(backup);
    expect(parseBackup(text({ ...websiteBackup, games: null })).games).toBeUndefined();
    expect(parseBackup(text({ ...websiteBackup, games: [] })).games).toBeUndefined();
    expect(() => parseBackup(text({ ...websiteBackup, games: [{ ...game, won: 1 }] }))).toThrow(NotABackupError);
    expect(() => parseBackup(text({ ...websiteBackup, games: { g1: game } }))).toThrow(NotABackupError);
  });

  it('drops fields that are not part of the format', () => {
    const backup = parseBackup(text(withDeck({ extra: '<script>' })));
    expect(Object.keys(backup.decks[0])).not.toContain('extra');
  });
});
