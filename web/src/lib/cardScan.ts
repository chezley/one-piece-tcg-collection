// Card scanning: reads card numbers and grading-slab labels from camera text
// (OCR). Same logic as OnePieceTCG/OnePieceTCG/Catalog/CardScan.swift on iOS and
// android/app/src/main/java/com/chezley/onepiecetcg/domain/CardScan.kt on
// Android: change them together, and keep cardScan.test.ts, CardScanTests.swift
// and CardScanTest.kt on the same cases.
//
// The scanner (Collection → Scan) runs text recognition on the camera picture and
// hands the text to `matchCardIds`, which finds the card number printed
// bottom-right (`OP05-119`, `ST01-001`, `EB01-001`, `PRB01-001`, `P-001`) despite
// OCR noise (O/0, I/1/l, S/5, B/8, stray spaces, a missing hyphen). Only IDs that
// exist in the catalog count. `parseSlabLabel` reads a grading slab's label
// (company, grade, cert number). `ScanStabilizer` decides when a read is steady
// enough to add, and when the same card number may count again (the next copy in
// a stack).
import { CopyWatch, type WatchView } from './artMatch';
import type { Grading, GradingCompany } from './grading';

// Card number templates: L = letter, D = digit, '-' = optional separator.
const TEMPLATES = ['LLDD-DDD', 'LLLDD-DDD', 'L-DDD'] as const;

// What OCR commonly reads in place of a letter / a digit.
const AS_LETTER: Record<string, string> = { '0': 'O', '1': 'I', '5': 'S', '8': 'B', '6': 'G', '2': 'Z' };
const AS_DIGIT: Record<string, string> = {
  O: '0', Q: '0', D: '0', U: '0',
  I: '1', L: '1', '|': '1', '!': '1',
  S: '5', B: '8', Z: '2', G: '6',
};
const SEPARATORS = new Set(['-', '#']);

const isLetter = (c: string | undefined) => c !== undefined && c >= 'A' && c <= 'Z';
const isDigit = (c: string | undefined) => c !== undefined && c >= '0' && c <= '9';

/**
 * OCR text in the form the matcher reads: upper case, dashes and the
 * underscore made '-', and each run of whitespace one space.
 */
export function normalizeScanText(text: string): string {
  return text
    .toUpperCase()
    .replace(/[‐-―−_~=]/g, '-')
    .replace(/\s+/g, ' ');
}

/** Reads one template at `start` of normalized text: the card ID it spells, or null. */
function readTemplate(s: string, start: number, template: string): string | null {
  let out = '';
  let i = start;
  for (const kind of template) {
    // A stray space inside the number ("OP05 - 119", "OP05 119").
    if (i > start && s[i] === ' ') i++;
    const c = s[i];
    if (kind === '-') {
      if (c !== undefined && SEPARATORS.has(c)) i++;
      out += '-';
      continue;
    }
    if (c === undefined) return null;
    const mapped = kind === 'L' ? (isLetter(c) ? c : AS_LETTER[c]) : isDigit(c) ? c : AS_DIGIT[c];
    if (!mapped) return null;
    out += mapped;
    i++;
  }
  // Digits right after the number don't rule it out: OCR often glues the
  // rarity printed next to it on as digits ("OP05-119 SEC" → "OP05-11968").
  return out;
}

/**
 * The catalog card IDs in OCR text, in the order they appear, each once.
 * `catalogIds` is the set of known card IDs (base IDs like `OP05-119`).
 */
export function matchCardIds(text: string, catalogIds: ReadonlySet<string>): string[] {
  const s = normalizeScanText(text);
  const found: string[] = [];
  for (let i = 0; i < s.length; i++) {
    // An ID starts a word: not right after another letter ("UP001", "STOP05-…").
    if (isLetter(s[i - 1])) continue;
    for (const template of TEMPLATES) {
      const id = readTemplate(s, i, template);
      if (id && catalogIds.has(id) && !found.includes(id)) found.push(id);
    }
  }
  return found;
}

// --- Grading slabs --------------------------------------------------------

/** What a slab's label says. `company` is never 'Other'. */
export interface SlabReading {
  company: GradingCompany;
  grade: number;
  certNumber?: string;
  /** BGS 10 Black Label. */
  blackLabel?: boolean;
  /**
   * The art's variety as printed on the label ("MANGA ALTERNATE ART",
   * "PARALLEL", "SP CARD"…), when one was read. Narrows the art when the PSA
   * cert lookup can't (certLookup.ts → certPrintingChoice).
   */
  variety?: string;
}

// Company names as printed on labels, in the order they're checked.
const COMPANY_PATTERNS: Array<[GradingCompany, RegExp]> = [
  ['PSA', /\bPSA\b|PROFESSIONAL SPORTS AUTHENTICATOR/],
  ['BGS', /\bBGS\b|BECKETT?\b/],
  ['CGC', /\bCGC\b/],
  ['TAG', /\bTAG\b/],
  ['ARS', /\bARS\b/],
];

// A Beckett label, when the word "BECKETT" (small, under the logo) isn't read:
// two of its subgrade names, "BLACK LABEL", or a 10-digit cert starting "00".
const BGS_SUBGRADES = /\b(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\b/g;
const BGS_CERT = /(?<![0-9])00[0-9]{8}(?![0-9])/;
function looksLikeBeckett(upper: string): boolean {
  const subgrades = new Set([...upper.matchAll(BGS_SUBGRADES)].map((m) => m[1]));
  return subgrades.size >= 2 || /BLACK\s*LABEL/.test(upper) || BGS_CERT.test(upper);
}

// A grade name right before the number ("GEM MT 10", "NM-MT 8") …
const WORD_BEFORE = /(?<![A-Z])(MI?NT|MT|PRISTINE|PERFECT|NM|EX|VG|GOOD|FAIR|POOR|AUTHENTIC)\+?\s*$/;
// … or right after it ("9.5 GEM MINT", "10 PRISTINE", "10 BLACK LABEL").
const WORD_AFTER = /^\+?\s*(GEM|PRISTINE|PERFECT|MINT|NM|NEAR|EX|VG|GOOD|FAIR|POOR|BLACK)(?![A-Z])/;
// The company right before the number ("ARS 10+", "TAG 9").
const COMPANY_BEFORE = /(?<![A-Z])(PSA|BGS|CGC|TAG|ARS)\s*$/;
// BGS / CGC subgrades: the number after these isn't the overall grade.
const SUBGRADE_BEFORE = /(CENTERING|CENTRING|CORNERS|EDGES|SURFACE)\s*$/;
// Grade candidates: 1–2 characters (digits, or O/I/L read for 0/1) and maybe
// ".5", standing alone: not part of a longer number, a card number or a word.
const GRADE_CANDIDATE = /(?<![0-9A-Z.,])([0-9OIL|]{1,2})(?:\s*[.,]\s*([0-9]))?(?![0-9A-Z])/g;
const CERT_NUMBER = /(?<![0-9])[0-9]{7,12}(?![0-9])/;
// Varieties as graders print them on the label. Only phrases a card's own text
// never has, since the OCR text holds the card as well as the label.
const LABEL_VARIETY =
  /\b(?:RED\s+)?(?:SUPER\s+)?MANGA(?:\s+(?:ALTERNATE|ALT\.?)\s+ART)?\b|\b(?:SUPER\s+)?(?:ALTERNATE|ALT\.?)\s+ART\b|\bPARALLEL\b|\b(?:SP|SPECIAL)\s+CARD\b|\bTREASURE\s+RARE\b|\bPRE-?\s?RELEASE\b/;

/** A grade written with OCR noise ("1O", "9 .5", "9,5"): 1 to 10 in halves, or null. */
function gradeValue(whole: string, half: string | undefined): number | null {
  if (!/[0-9]/.test(whole)) return null; // "IO" is a word, not a grade
  let n = Number(whole.replace(/O/g, '0').replace(/[IL|]/g, '1'));
  if (half !== undefined) {
    if (half !== '0' && half !== '5') return null;
    if (half === '5') n += 0.5;
  }
  return n >= 1 && n <= 10 ? n : null;
}

/**
 * Reads a grading slab's label from OCR text: the company (PSA, BGS/Beckett,
 * CGC, TAG, ARS; a Beckett label is also known by its subgrades or cert when
 * the name isn't read), the grade (halves allowed) and the cert number. Null when no
 * company or no grade is found: the scan is then treated as a raw card.
 *
 * The grade is the first candidate next to a grade name ("GEM MT 10") or
 * right after the company ("ARS10+"); otherwise the first candidate that isn't
 * a subgrade. The cert number is the first run of 7 to 12 digits. The
 * variety is the first label phrase naming the art ("MANGA ALTERNATE ART").
 */
export function parseSlabLabel(text: string): SlabReading | null {
  const upper = text
    .toUpperCase()
    .replace(/[\u2010-\u2015\u2212]/g, '-')
    // "ARS10+" → "ARS 10+", so the grade stands alone.
    .replace(/(PSA|BGS|CGC|TAG|ARS)(?=[0-9])/g, '$1 ');
  let company: GradingCompany | null = null;
  let companyAt = Infinity;
  for (const [c, re] of COMPANY_PATTERNS) {
    const m = re.exec(upper);
    if (m && m.index < companyAt) {
      company = c;
      companyAt = m.index;
    }
  }
  if (!company && looksLikeBeckett(upper)) company = 'BGS';
  if (!company) return null;

  let named: number | null = null;
  let first: number | null = null;
  for (const m of upper.matchAll(GRADE_CANDIDATE)) {
    const value = gradeValue(m[1], m[2]);
    if (value === null) continue;
    const at = m.index ?? 0;
    const before = upper.slice(0, at);
    if (SUBGRADE_BEFORE.test(before)) continue;
    const after = upper.slice(at + m[0].length);
    if (WORD_BEFORE.test(before) || WORD_AFTER.test(after) || COMPANY_BEFORE.test(before)) {
      named = value;
      break;
    }
    if (first === null) first = value;
  }
  const grade = named ?? first;
  if (grade === null) return null;

  const reading: SlabReading = { company, grade };
  const cert = CERT_NUMBER.exec(upper);
  if (cert) reading.certNumber = cert[0];
  if (company === 'BGS' && grade === 10 && /BLACK\s*LABEL/.test(upper)) reading.blackLabel = true;
  const variety = LABEL_VARIETY.exec(upper);
  if (variety) reading.variety = variety[0].replace(/\s+/g, ' ');
  return reading;
}

/** A slab reading as a collection grading. */
export function slabGrading(reading: SlabReading): Grading {
  const g: Grading = { company: reading.company, grade: reading.grade };
  if (reading.certNumber) g.certNumber = reading.certNumber;
  if (reading.blackLabel) g.blackLabel = true;
  return g;
}

/**
 * Whether the text shows a card's name, ignoring case, spaces and punctuation. The number is
 * small and often missed in a frame; the name then tells the card is still in view.
 */
export function showsName(text: string, name: string | null | undefined): boolean {
  const letters = (s: string) => s.toUpperCase().replace(/[^A-Z0-9]/g, '');
  // "Zephyr(Navy)" is printed as Zephyr.
  const wanted = letters((name ?? '').replace(/\(.*$/, ''));
  return wanted.length >= 3 && letters(text).includes(wanted);
}

/** Digits OCR takes for one another in the small card number. */
const LOOKALIKES: Record<string, string> = { '0': '689', '1': '7', '3': '58', '5': '368', '6': '058', '7': '1', '8': '03569', '9': '08' };

/**
 * Checks the numbers read against the names in the text, since one digit is easily
 * misread (OP12-043 as OP12-048). IDs whose name is shown come first. When none is,
 * the one ID that differs by a lookalike digit (also in the set: OP06-047 as OP05-047)
 * and does have its name shown replaces the misread one. `sure` is false when no name backs the first ID.
 */
export function confirmIds(ids: readonly string[], text: string, nameOf: (id: string) => string | undefined): { ids: string[]; sure: boolean } {
  // Names in brackets are other cards, in the effect text.
  const own = text.replace(/\[[^\]\n]*\]/g, ' ');
  const shown = (id: string) => showsName(own, nameOf(id));
  const named = ids.filter(shown);
  if (named.length > 0) return { ids: [...named, ...ids.filter((id) => !named.includes(id))], sure: true };
  for (const id of ids) {
    const similar: string[] = [];
    for (let i = 0; i < id.length; i++) {
      for (const d of LOOKALIKES[id[i]] ?? '') {
        const other = id.slice(0, i) + d + id.slice(i + 1);
        if (shown(other)) similar.push(other);
      }
    }
    if (similar.length === 1) return { ids: [similar[0], ...ids.filter((x) => x !== id)], sure: true };
  }
  return { ids: [...ids], sure: false };
}

// --- Steady reads ---------------------------------------------------------

/**
 * Turns per-frame reads into scans. A card number counts once it is read in
 * `requiredReads` frames in a row (twice as many when its name isn't seen). The same
 * number then doesn't count again until it has been out of view for `clearFrames`
 * frames in a row (take the card away, show the next copy) or another card has
 * counted — unless the pictures (`see`) show another copy was put on top of it. While
 * the pictures show that nothing moved, nothing counts, whatever is read.
 */
export class ScanStabilizer {
  private candidate: string | null = null;
  private streak = 0;
  private locked: string | null = null;
  private missing = 0;
  /** Frames in a row without a number. */
  private blank = 0;
  /** Copies that came since the card counted, seen in the picture but not read yet. */
  private copies = 0;
  /** Something came that looks different: a copy only if the same number is read on it. */
  private other = false;
  /** Something else may lie there now, so another number may count. */
  private changed = false;
  /** The next text may still be from before the last card came. */
  private stale = false;
  private readonly watch = new CopyWatch();

  constructor(
    private readonly requiredReads = 2,
    private readonly clearFrames = 3,
  ) {}

  /** The card that counted last, while it is still in view. */
  get lockedId(): string | null {
    return this.locked;
  }

  /** The next picture of the guide, about every 0.05 s: notices another copy of the card that counted last. */
  see(view: WatchView): void {
    if (this.locked === null) return;
    const came = this.watch.see(view);
    if (came === null) return;
    this.changed = true;
    if (came === 'moved') return;
    if (came === 'copy') this.copies++;
    this.other = came === 'other';
    this.stale = this.other;
  }

  /**
   * The card IDs read in one frame (best first); returns a card ID when it counts as a new scan.
   * `shows`: whether the frame shows a card's name: often the name can be read when the small number can't.
   * `sure`: the card's name backs the number (`confirmIds`).
   */
  push(ids: readonly string[], sure = true, shows: (id: string) => boolean = () => false): string | null {
    const id = ids[0] ?? null;
    if (this.locked !== null) {
      const fresh = !this.stale;
      this.stale = false;
      if (id === this.locked || ((id === null || !sure) && shows(this.locked))) {
        this.missing = 0;
        this.candidate = null;
        this.streak = 0;
        if (this.copies > 0) this.copies--;
        else if (!fresh) return null;
        else if (this.other) {
          this.other = false;
          this.watch.accept();
        } else {
          this.changed = false;
          return null;
        }
        return this.locked;
      }
      // The card lies where it lay: a misread, or no number read at all.
      if (this.watch.unchanged && !this.changed) {
        this.missing = 0;
        this.candidate = null;
        this.streak = 0;
        return null;
      }
      if (ids.includes(this.locked)) this.missing = 0;
      else if (++this.missing >= this.clearFrames && this.copies === 0) this.locked = null;
    }
    if (id === null && this.candidate !== null && shows(this.candidate)) {
      this.blank = 0;
      return this.read(this.candidate, true);
    }
    if (id === null) {
      // The small number is often missed in a frame: that alone doesn't start the count again.
      if (++this.blank >= this.clearFrames) {
        this.candidate = null;
        this.streak = 0;
      }
      return null;
    }
    this.blank = 0;
    return this.read(id, sure);
  }

  private read(id: string, sure: boolean): string | null {
    if (id === this.candidate) this.streak++;
    else {
      this.candidate = id;
      this.streak = 1;
    }
    if (this.streak < (sure ? this.requiredReads : 2 * this.requiredReads)) return null;
    this.locked = id;
    this.missing = 0;
    this.forgetCopies();
    return id;
  }

  /** Forgets everything (after a pause, or when the user closes the confirm sheet). */
  reset(): void {
    this.candidate = null;
    this.streak = 0;
    this.locked = null;
    this.missing = 0;
    this.forgetCopies();
  }

  private forgetCopies(): void {
    this.copies = 0;
    this.other = false;
    this.changed = false;
    this.stale = false;
    this.watch.restart();
  }
}

/** A tally line in continuous mode: "OP05-119", "OP05-119_p1", "OP05-119 · PSA 10". */
export function scanTallyLabel(printing: string, grading?: Pick<Grading, 'company' | 'companyName' | 'grade'>): string {
  if (!grading) return printing;
  const company = grading.company === 'Other' ? grading.companyName?.trim() || 'Other' : grading.company;
  const grade = Number.isInteger(grading.grade) ? String(grading.grade) : grading.grade.toFixed(1);
  return `${printing} · ${company} ${grade}`;
}
