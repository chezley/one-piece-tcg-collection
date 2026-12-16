// Friend QR codes (ticket #214). Same cases as android/.../ui/decks/FriendQrTest.kt and FriendQRTests.swift.
import jsQR from 'jsqr';
import { describe, expect, it } from 'vitest';
import { inviteLink, parseFriendCode } from '../lib/friends';
import { friendQr } from './FriendQr';

/** Reads a QR code back the way a camera would: `scale` pixels per module, 2-module quiet zone. */
function read(text: string, scale = 4): string | undefined {
  const qr = friendQr(text);
  const modules = qr.getModuleCount() + 4;
  const size = modules * scale;
  const pixels = new Uint8ClampedArray(size * size * 4).fill(255);
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const mx = Math.floor(x / scale) - 2;
      const my = Math.floor(y / scale) - 2;
      if (mx >= 0 && my >= 0 && mx < modules - 4 && my < modules - 4 && qr.isDark(my, mx)) {
        pixels.fill(0, (y * size + x) * 4, (y * size + x) * 4 + 3);
      }
    }
  }
  return jsQR(pixels, size, size)?.data;
}

describe('friend QR codes', () => {
  it('a friend QR code holds the invite link', () => {
    expect(read(inviteLink('K7QM2XPA'))).toBe('https://logposedeck.com/friend/K7QM2XPA');
  });

  it('scanning a friend QR code gives the friend code', () => {
    expect(parseFriendCode(read(inviteLink('K7QM2XPA'))!)).toBe('K7QM2XPA');
    expect(parseFriendCode(read(inviteLink('K7QM2XPA', 'https://optcg-develop.chezley-1997.workers.dev'))!)).toBe('K7QM2XPA');
  });

  it('other QR codes give no friend code', () => {
    expect(parseFriendCode(read('https://logposedeck.com/scan')!)).toBeNull();
    expect(parseFriendCode(read('WIFI:S:home;T:WPA;P:secret;;')!)).toBeNull();
  });
});
