// Same cases as CertLookupTests.swift (iOS) and CertLookupTest.kt (Android).
import { describe, expect, it } from 'vitest';
import {
  canLookUpCert, certCardId, certGrading, certLookupPath, certPrintingChoice, certPrintings, certSummary, lookUpCert, parseCertInfo,
  type CertInfo,
} from './certLookup';

const SHANKS: CertInfo = {
  company: 'PSA', certNumber: '87654321', grade: 10, gradeLabel: 'GEM MT 10', year: '2022',
  brand: 'ONE PIECE JAPANESE ROMANCE DAWN', category: 'TCG CARDS', cardNumber: 'OP01-120', subject: 'SHANKS', variety: 'PARALLEL',
};
// A card with every kind of printing.
const CARD = {
  id: 'OP01-120',
  variants: ['OP01-120_r1', 'OP01-120_p3', 'OP01-120_p1', 'OP01-120_p2'],
  variantRarities: { 'OP01-120_p1': 'SEC', 'OP01-120_p2': 'MR', 'OP01-120_p3': 'SP' } as Record<string, string>,
};
const CATALOG = new Set(['OP01-120', 'ST01-001', 'P-001']);

describe('PSA cert lookup', () => {
  it('looks up PSA labels with a cert number only', () => {
    expect(canLookUpCert({ company: 'PSA', grade: 10, certNumber: '87654321' })).toBe(true);
    expect(canLookUpCert({ company: 'PSA', grade: 10, certNumber: '123456789012' })).toBe(true);
    expect(canLookUpCert({ company: 'PSA', grade: 10 })).toBe(false);
    expect(canLookUpCert({ company: 'PSA', grade: 10, certNumber: '123456' })).toBe(false);
    expect(canLookUpCert({ company: 'BGS', grade: 9.5, certNumber: '0012345678' })).toBe(false);
    expect(canLookUpCert(null)).toBe(false);
    expect(certLookupPath('87654321')).toBe('/api/cert/psa/87654321');
  });

  it('parses the endpoint’s answer', () => {
    expect(parseCertInfo(JSON.parse(JSON.stringify(SHANKS)))).toEqual(SHANKS);
    expect(parseCertInfo({ company: 'PSA', certNumber: '1234567', grade: null, subject: ' LUFFY ' })).toEqual({
      company: 'PSA', certNumber: '1234567', grade: null, gradeLabel: '', year: '', brand: '', category: '', cardNumber: '', subject: 'LUFFY', variety: '',
    });
    expect(parseCertInfo({ ...SHANKS, grade: 9.3 })?.grade).toBeNull();
    expect(parseCertInfo({ ...SHANKS, grade: 11 })?.grade).toBeNull();
    expect(parseCertInfo({ error: 'not_found' })).toBeNull();
    expect(parseCertInfo({ ...SHANKS, certNumber: '' })).toBeNull();
    expect(parseCertInfo('junk')).toBeNull();
    expect(parseCertInfo(null)).toBeNull();
  });

  it('finds the card from PSA’s card number', () => {
    expect(certCardId(SHANKS, CATALOG)).toBe('OP01-120');
    expect(certCardId({ ...SHANKS, cardNumber: 'OP01 120' }, CATALOG)).toBe('OP01-120');
    expect(certCardId({ ...SHANKS, cardNumber: 'ST01-001' }, CATALOG)).toBe('ST01-001');
    expect(certCardId({ ...SHANKS, cardNumber: '120' }, CATALOG)).toBeNull();
    expect(certCardId({ ...SHANKS, cardNumber: 'OP09-999' }, CATALOG)).toBeNull();
    expect(certCardId({ ...SHANKS, cardNumber: '' }, CATALOG)).toBeNull();
  });

  it('takes PSA’s grade and cert, else the label’s grade', () => {
    expect(certGrading(SHANKS, { company: 'PSA', grade: 9, certNumber: '87654320' })).toEqual({ company: 'PSA', grade: 10, certNumber: '87654321' });
    expect(certGrading({ ...SHANKS, grade: 8.5 })).toEqual({ company: 'PSA', grade: 8.5, certNumber: '87654321' });
    expect(certGrading({ ...SHANKS, grade: null }, { company: 'PSA', grade: 9 })).toEqual({ company: 'PSA', grade: 9, certNumber: '87654321' });
  });

  it('narrows the art from PSA’s variety', () => {
    expect(certPrintings(CARD, '')).toEqual(['OP01-120', 'OP01-120_r1']);
    expect(certPrintings(CARD, 'PARALLEL')).toEqual(['OP01-120_p1']);
    expect(certPrintings(CARD, 'Alternate Art')).toEqual(['OP01-120_p1']);
    expect(certPrintings(CARD, 'ALT ART')).toEqual(['OP01-120_p1']);
    expect(certPrintings(CARD, 'MANGA ALTERNATE ART')).toEqual(['OP01-120_p2']);
    expect(certPrintings(CARD, 'SP')).toEqual(['OP01-120_p3']);
    expect(certPrintings(CARD, 'SPECIAL CARD')).toEqual(['OP01-120_p3']);
    expect(certPrintings(CARD, 'TREASURE RARE')).toEqual([]);
    expect(certPrintings(CARD, '1ST EDITION')).toEqual([]);
    // Only special parallels: "PARALLEL" still means one of them.
    const onlySpecial = { id: 'X-001', variants: ['X-001_p1', 'X-001_p2'], variantRarities: { 'X-001_p1': 'SP', 'X-001_p2': 'MR' } };
    expect(certPrintings(onlySpecial, 'PARALLEL')).toEqual(['X-001_p1', 'X-001_p2']);
    expect(certPrintings({ id: 'X-001', variants: [] }, 'PARALLEL')).toEqual([]);
    // No printing of that rarity: "MANGA ALTERNATE ART" is still an alt art.
    const noManga = { id: 'X-002', variants: ['X-002_p1', 'X-002_p2'], variantRarities: { 'X-002_p1': 'SEC', 'X-002_p2': 'SP' } };
    expect(certPrintings(noManga, 'MANGA ALTERNATE ART')).toEqual(['X-002_p1']);
  });

  it('tells a manga art from its red version (OP13)', () => {
    const luffy = {
      id: 'OP13-118',
      variants: ['OP13-118_p1', 'OP13-118_p2', 'OP13-118_p3', 'OP13-118_p4'],
      variantRarities: { 'OP13-118_p1': 'SEC', 'OP13-118_p2': 'MR', 'OP13-118_p3': 'MR', 'OP13-118_p4': 'SP' },
    };
    expect(certPrintings(luffy, 'MANGA ALTERNATE ART')).toEqual(['OP13-118_p2']);
    expect(certPrintings(luffy, 'RED MANGA ALTERNATE ART')).toEqual(['OP13-118_p3']);
    expect(certPrintings(luffy, 'ALTERNATE ART')).toEqual(['OP13-118_p1']);
    // One manga art and its reprint: both still allowed.
    const shanks = { id: 'OP01-120', variants: ['OP01-120_p2', 'OP01-120_r2'], variantRarities: { 'OP01-120_p2': 'MR', 'OP01-120_r2': 'MR' } };
    expect(certPrintings(shanks, 'RED MANGA')).toEqual(['OP01-120_p2', 'OP01-120_r2']);
  });

  it('chooses among the printings the variety allows', () => {
    expect(certPrintingChoice(CARD, SHANKS)).toEqual({ printings: ['OP01-120_p1'], certain: true });
    expect(certPrintingChoice(CARD, { ...SHANKS, variety: '' })).toEqual({ printings: ['OP01-120', 'OP01-120_r1'], certain: false });
    expect(certPrintingChoice({ id: 'P-001', variants: [] }, { ...SHANKS, variety: '' })).toEqual({ printings: ['P-001'], certain: true });
    const all = ['OP01-120', 'OP01-120_p1', 'OP01-120_p2', 'OP01-120_p3', 'OP01-120_r1'];
    expect(certPrintingChoice(CARD, { ...SHANKS, variety: 'TREASURE RARE' })).toEqual({ printings: all, certain: false });
    expect(certPrintingChoice(CARD, null)).toEqual({ printings: all, certain: false });
  });

  it('uses the label’s variety when PSA gives no answer', () => {
    const all = ['OP01-120', 'OP01-120_p1', 'OP01-120_p2', 'OP01-120_p3', 'OP01-120_r1'];
    const label = { company: 'PSA' as const, grade: 10, certNumber: '148961967', variety: 'MANGA ALTERNATE ART' };
    expect(certPrintingChoice(CARD, null, label)).toEqual({ printings: ['OP01-120_p2'], certain: true });
    // PSA's answer wins over the label.
    expect(certPrintingChoice(CARD, SHANKS, label)).toEqual({ printings: ['OP01-120_p1'], certain: true });
    // A label without a variety read says nothing (OCR may have missed it).
    expect(certPrintingChoice(CARD, null, { company: 'PSA', grade: 10 })).toEqual({ printings: all, certain: false });
  });

  it('sums the cert up in one line', () => {
    expect(certSummary(SHANKS)).toBe('2022 · ONE PIECE JAPANESE ROMANCE DAWN · SHANKS · PARALLEL');
    expect(certSummary({ ...SHANKS, year: '', variety: '' })).toBe('ONE PIECE JAPANESE ROMANCE DAWN · SHANKS');
  });

  it('asks the website, and gives null on any failure', async () => {
    const urls: string[] = [];
    const answer = (status: number, body: unknown) =>
      (async (url: string) => {
        urls.push(url);
        return new Response(JSON.stringify(body), { status });
      }) as unknown as typeof fetch;
    expect(await lookUpCert('87654321', answer(200, SHANKS), 'https://logposedeck.com')).toEqual(SHANKS);
    expect(urls).toEqual(['https://logposedeck.com/api/cert/psa/87654321']);
    expect(await lookUpCert('87654321', answer(404, { error: 'not_found' }))).toBeNull();
    expect(urls[1]).toBe('/api/cert/psa/87654321');
    expect(await lookUpCert('87654321', answer(503, { error: 'unavailable' }))).toBeNull();
    expect(await lookUpCert('87654321', (async () => { throw new Error('offline'); }) as unknown as typeof fetch)).toBeNull();
  });
});
