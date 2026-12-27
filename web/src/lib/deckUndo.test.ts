// Same cases as OnePieceTCG/OnePieceTCGTests/DeckUndoTests.swift and
// android/app/src/test/java/com/chezley/onepiecetcg/domain/DeckUndoTest.kt.
import { describe, expect, it } from 'vitest';
import { canRedo, canUndo, EMPTY_HISTORY, recordChange, redo, sameSnapshot, snapshotOf, undo, undoKey, UNDO_LIMIT, type DeckSnapshot } from './deckUndo';

const snap = (cards: Record<string, number>, art: Record<string, string> = {}, artCopies: Record<string, number> = {}): DeckSnapshot => ({ cards, art, artCopies });
const empty = snap({});
const one = snap({ 'OP01-016': 1 });
const four = snap({ 'OP01-016': 4 });

describe('snapshotOf', () => {
  it('treats absent art as empty and leaves out zero counts', () => {
    expect(snapshotOf({ cards: { 'OP01-016': 2, 'OP01-017': 0 } })).toEqual(snap({ 'OP01-016': 2 }));
    expect(snapshotOf({ cards: {}, art: { 'OP01-016': 'OP01-016_p1' }, artCopies: { 'OP01-016_p2': 1, 'OP01-016': 0 } })).toEqual(
      snap({}, { 'OP01-016': 'OP01-016_p1' }, { 'OP01-016_p2': 1 }),
    );
  });
});

describe('sameSnapshot', () => {
  it('compares cards, art and mixed arts', () => {
    expect(sameSnapshot(snap({ a: 1, b: 2 }), snap({ b: 2, a: 1 }))).toBe(true);
    expect(sameSnapshot(one, four)).toBe(false);
    expect(sameSnapshot(one, snap({ 'OP01-017': 1 }))).toBe(false);
    expect(sameSnapshot(one, snap({ 'OP01-016': 1 }, { 'OP01-016': 'OP01-016_p1' }))).toBe(false);
    expect(sameSnapshot(one, snap({ 'OP01-016': 1 }, {}, { 'OP01-016_p1': 1 }))).toBe(false);
  });
});

describe('undo history', () => {
  it('starts with nothing to undo or redo', () => {
    expect(canUndo(EMPTY_HISTORY)).toBe(false);
    expect(canRedo(EMPTY_HISTORY)).toBe(false);
    expect(undo(EMPTY_HISTORY, empty)).toBeNull();
    expect(redo(EMPTY_HISTORY, empty)).toBeNull();
  });

  it('records what changed, and ignores a change that changed nothing (a refused add)', () => {
    const h = recordChange(EMPTY_HISTORY, empty, one);
    expect(h.undo).toEqual([empty]);
    expect(recordChange(h, one, snap({ 'OP01-016': 1 }))).toBe(h);
  });

  it('undoes to the snapshot before the change, even when the add was capped', () => {
    // "+4" with 3 copies in the deck only adds 1: undo goes back to 3, not to −1.
    const three = snap({ 'OP01-016': 3 });
    const h = recordChange(EMPTY_HISTORY, three, four);
    const step = undo(h, four)!;
    expect(step.restore).toEqual(three);
    expect(canUndo(step.history)).toBe(false);
    expect(canRedo(step.history)).toBe(true);
  });

  it('redoes what was undone, and undo / redo walk back and forth', () => {
    let h = recordChange(EMPTY_HISTORY, empty, one);
    h = recordChange(h, one, four);
    const u1 = undo(h, four)!;
    expect(u1.restore).toEqual(one);
    const u2 = undo(u1.history, one)!;
    expect(u2.restore).toEqual(empty);
    expect(undo(u2.history, empty)).toBeNull();
    const r1 = redo(u2.history, empty)!;
    expect(r1.restore).toEqual(one);
    const r2 = redo(r1.history, one)!;
    expect(r2.restore).toEqual(four);
    expect(redo(r2.history, four)).toBeNull();
    expect(r2.history).toEqual({ undo: [empty, one], redo: [] });
  });

  it('a new change after undo clears redo', () => {
    const h = recordChange(EMPTY_HISTORY, empty, one);
    const u = undo(h, one)!;
    const after = recordChange(u.history, empty, four);
    expect(after).toEqual({ undo: [empty], redo: [] });
  });

  it('records art changes', () => {
    const art = snap({ 'OP01-016': 1 }, { 'OP01-016': 'OP01-016_p1' });
    const u = undo(recordChange(EMPTY_HISTORY, one, art), art)!;
    expect(u.restore).toEqual(one);
  });

  it(`keeps the last ${UNDO_LIMIT} steps`, () => {
    let h = EMPTY_HISTORY;
    for (let i = 0; i < UNDO_LIMIT + 5; i++) h = recordChange(h, snap({ a: i + 1000 }), snap({ a: i + 1001 }));
    expect(h.undo).toHaveLength(UNDO_LIMIT);
    expect(h.undo[0]).toEqual(snap({ a: 1005 }));
  });
});

describe('undoKey', () => {
  it('Z undoes, Shift+Z and Y redo', () => {
    expect(undoKey('z', true, false, false)).toBe('undo');
    expect(undoKey('Z', true, true, false)).toBe('redo');
    expect(undoKey('y', true, false, false)).toBe('redo');
  });

  it('needs the command key, without Alt', () => {
    expect(undoKey('z', false, false, false)).toBeNull();
    expect(undoKey('z', true, false, true)).toBeNull();
    expect(undoKey('y', true, true, false)).toBeNull();
    expect(undoKey('x', true, false, false)).toBeNull();
  });
});
