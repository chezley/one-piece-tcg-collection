import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  APP_NAME, CONTACT_URL, COPYRIGHT, CREDITS, DATA_SOURCES, DISCLAIMER, PRIVACY_POLICY, PRIVACY_UPDATED,
  allLegalStrings,
} from './legal';

// Same cases as OnePieceTCGTests/LegalTests.swift.
describe('legal text', () => {
  it('names the app and says it is unofficial and unaffiliated', () => {
    expect(APP_NAME).toBe('LogPoseDeck');
    expect(DISCLAIMER).toContain('unofficial, fan-made app');
    for (const owner of ['Bandai', 'Bandai Namco', 'Shueisha', 'Toei Animation', 'Eiichiro Oda']) {
      expect(DISCLAIMER).toContain(owner);
    }
    expect(COPYRIGHT).toBe('©Eiichiro Oda/Shueisha, Toei Animation');
  });

  it('lists every data source once, with an https link', () => {
    expect(DATA_SOURCES.map((s) => s.id)).toEqual([
      'bandai', 'bandai-tcg-plus', 'card-kaizoku', 'limitless', 'optcg-gg', 'optcgapi', 'tcgplayer', 'cardmarket', 'x',
    ]);
    for (const s of DATA_SOURCES) expect(s.url).toMatch(/^https:\/\//);
  });

  it('credits the sources on the pages that show their data', () => {
    expect(CREDITS.tournaments).toContain('Limitless TCG');
    expect(CREDITS.playRates).toContain('Limitless TCG');
    expect(CREDITS.spoilers).toContain('Card Kaizoku');
    expect(CREDITS.spoilers).toContain('OPTCG.GG');
    expect(CREDITS.pricesTcgplayer).toContain('TCGplayer');
    expect(CREDITS.pricesCardmarket).toContain('Cardmarket');
    expect(CREDITS.catalog).toContain(COPYRIGHT);
  });

  it('has a dated privacy policy that covers optional accounts', () => {
    expect(PRIVACY_UPDATED).toMatch(/^\d{4}-\d{2}-\d{2}$/);
    expect(PRIVACY_POLICY[0].title).toBe('The short version');
    expect(PRIVACY_POLICY[0].paragraphs[0]).toContain('Signing in is optional.');
    expect(PRIVACY_POLICY[0].paragraphs[0]).toContain('we never sell or share your personal data.');
    const accounts = PRIVACY_POLICY.find((s) => s.title === 'Accounts')!.paragraphs.join(' ');
    for (const s of ['Apple, Google or Discord', 'never see or store a password', 'Export account data', 'Delete account', 'Cloudflare D1']) {
      expect(accounts).toContain(s);
    }
    expect(PRIVACY_POLICY.map((s) => s.title)).toContain('Contact');
    expect(CONTACT_URL).toMatch(/^https:\/\//);
  });

  it('keeps strings free of characters that read differently in Swift', () => {
    for (const s of allLegalStrings()) {
      expect(s).not.toMatch(/["\\]/);
    }
  });

  it('matches the iOS app word for word (OnePieceTCG/OnePieceTCG/App/Legal.swift)', () => {
    const swift = readFileSync(
      fileURLToPath(new URL('../../../OnePieceTCG/OnePieceTCG/App/Legal.swift', import.meta.url)),
      'utf8',
    );
    // Swift literals in the file, in order; the web strings must be the same list.
    const literals = [...swift.matchAll(/"((?:[^"\\\n])*)"/g)].map((m) => m[1]);
    const missing = allLegalStrings().filter((s) => !literals.includes(s));
    expect(missing).toEqual([]);
    expect(literals.filter((s) => !allLegalStrings().includes(s))).toEqual([]);
  });
});
