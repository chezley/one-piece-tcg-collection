import { describe, expect, it } from 'vitest';
import { addOwned, quantityOf, setOwnedQuantity } from './collection';

describe('collection', () => {
  it('keeps conditions separate', () => {
    let owned = addOwned([], 'A', 'Near Mint', 2, 't');
    owned = addOwned(owned, 'A', 'Damaged', 1, 't');
    owned = addOwned(owned, 'A', 'Near Mint', 1, 't');
    expect(owned).toHaveLength(2);
    expect(quantityOf(owned, 'A')).toBe(4);
    expect(quantityOf(owned, 'A', 'Near Mint')).toBe(3);
  });
  it('rejects non-positive quantities', () => {
    expect(() => addOwned([], 'A', 'Near Mint', 0)).toThrow(RangeError);
    expect(() => addOwned([], 'A', 'Near Mint', -2)).toThrow(RangeError);
  });
  it('removes an entry when set to zero', () => {
    const owned = addOwned([], 'A', 'Near Mint', 2, 't');
    expect(setOwnedQuantity(owned, 'A', 'Near Mint', 0)).toEqual([]);
    expect(quantityOf(setOwnedQuantity(owned, 'A', 'Near Mint', 5), 'A')).toBe(5);
  });
});
