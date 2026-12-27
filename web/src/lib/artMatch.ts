// Picks the art (printing) of a scanned card by comparing the camera picture with
// each printing's art. Same logic as OnePieceTCG/OnePieceTCG/Catalog/ArtMatch.swift
// on iOS and android/app/src/main/java/com/chezley/onepiecetcg/domain/ArtMatch.kt on
// Android: change them together, and keep artMatch.test.ts, ArtMatchTests.swift
// and ArtMatchTest.kt on the same cases.
//
// Once the scanner has read a card number (cardScan.ts), only that card's
// printings are candidates, so a coarse comparison is enough: each image becomes
// an 8 × 11 grid of average colours, each channel normalised (mean 0, spread 1)
// so lighting and white balance matter little. The camera picture is cropped to
// the on-screen card guide, tried at a few sizes and positions (the card is
// rarely exactly in the guide; in a slab it is smaller and lower), and the
// closest printing wins — but only when it is clearly closer than any other art.
// Otherwise the scanner asks. Reprints usually share an art: printings whose
// arts are nearly identical count as one, and the first of them is picked.
//
// Thresholds were tuned on official card images under simulated camera
// conditions (lighting, colour cast, blur, noise, tilt, off-centre, JPEG).

export const GRID_W = 8;
export const GRID_H = 11;
/** The guide or art is first averaged down to this size (about the card's 63:88 shape). */
const WORK_W = 48;
const WORK_H = 66;
/** Added to each colour before taking shares. */
const DARK = 8;

/** The card guide drawn on the camera view: inset from the view's edges by these fractions. */
export const GUIDE_INSET_X = 0.12;
export const GUIDE_INSET_Y = 0.1;

/** Pick only when the best art is at most this far … */
export const MAX_DISTANCE = 0.65;
/** … and at least this much closer than the next different art. */
export const MIN_MARGIN = 0.15;
/** Printings whose arts are this close are the same art (a reprint). */
export const SAME_ART = 0.12;

export interface Rect {
  x: number;
  y: number;
  width: number;
  height: number;
}

/** RGBA pixels, 4 bytes per pixel, row by row. */
export interface Pixels {
  data: ArrayLike<number>;
  width: number;
  height: number;
}

/**
 * The guide's rectangle in camera-frame pixels. The frame fills a view of
 * `viewW` × `viewH` like CSS `object-fit: cover` (scaled to cover, centred,
 * the overflow cut off); the guide is inset from the view's edges.
 */
export function guideRect(frameW: number, frameH: number, viewW: number, viewH: number): Rect {
  const scale = Math.max(viewW / frameW, viewH / frameH);
  const offX = (frameW * scale - viewW) / 2;
  const offY = (frameH * scale - viewH) / 2;
  const x = (viewW * GUIDE_INSET_X + offX) / scale;
  const y = (viewH * GUIDE_INSET_Y + offY) / scale;
  return { x, y, width: (viewW * (1 - 2 * GUIDE_INSET_X)) / scale, height: (viewH * (1 - 2 * GUIDE_INSET_Y)) / scale };
}

/** Averages a rectangle of the pixels down to WORK_W × WORK_H RGB values. */
function resample(px: Pixels, r: Rect): Float64Array {
  const out = new Float64Array(WORK_W * WORK_H * 3);
  for (let oy = 0; oy < WORK_H; oy++) {
    const y0 = Math.max(0, Math.floor(r.y + (r.height * oy) / WORK_H));
    const y1 = Math.min(px.height, Math.max(y0 + 1, Math.ceil(r.y + (r.height * (oy + 1)) / WORK_H)));
    for (let ox = 0; ox < WORK_W; ox++) {
      const x0 = Math.max(0, Math.floor(r.x + (r.width * ox) / WORK_W));
      const x1 = Math.min(px.width, Math.max(x0 + 1, Math.ceil(r.x + (r.width * (ox + 1)) / WORK_W)));
      let red = 0;
      let green = 0;
      let blue = 0;
      let n = 0;
      for (let y = y0; y < y1; y++) {
        for (let x = x0; x < x1; x++) {
          const i = (y * px.width + x) * 4;
          red += px.data[i];
          green += px.data[i + 1];
          blue += px.data[i + 2];
          n++;
        }
      }
      const o = (oy * WORK_W + ox) * 3;
      if (n > 0) {
        out[o] = red / n;
        out[o + 1] = green / n;
        out[o + 2] = blue / n;
      }
    }
  }
  return out;
}

/**
 * The grid descriptor of a crop of the working image (in working-image pixels):
 * the shares of red and blue in each cell's light. Shares, not brightness, so a
 * shadow, a bright stripe or glare on the card changes little.
 */
function grid(work: Float64Array, cx: number, cy: number, cw: number, ch: number): number[] {
  const reds: number[] = [];
  const blues: number[] = [];
  for (let gy = 0; gy < GRID_H; gy++) {
    const y0 = Math.floor(cy + (ch * gy) / GRID_H);
    const y1 = Math.min(WORK_H, Math.max(y0 + 1, Math.ceil(cy + (ch * (gy + 1)) / GRID_H)));
    for (let gx = 0; gx < GRID_W; gx++) {
      const x0 = Math.floor(cx + (cw * gx) / GRID_W);
      const x1 = Math.min(WORK_W, Math.max(x0 + 1, Math.ceil(cx + (cw * (gx + 1)) / GRID_W)));
      let red = 0;
      let green = 0;
      let blue = 0;
      let n = 0;
      for (let y = y0; y < y1; y++) {
        for (let x = x0; x < x1; x++) {
          const o = (y * WORK_W + x) * 3;
          red += work[o];
          green += work[o + 1];
          blue += work[o + 2];
          n++;
        }
      }
      n = Math.max(1, n);
      // DARK keeps the noise of nearly black cells small.
      const light = (red + green + blue) / n + 3 * DARK;
      reds.push((red / n + DARK) / light);
      blues.push((blue / n + DARK) / light);
    }
  }
  return [...normalized(reds), ...normalized(blues)];
}

/** Mean 0, spread 1; a plain picture (no spread but rounding) stays flat. */
function normalized(values: number[]): number[] {
  const mean = values.reduce((s, v) => s + v, 0) / values.length;
  const sd = Math.sqrt(values.reduce((s, v) => s + (v - mean) ** 2, 0) / values.length);
  return values.map((v) => (sd < 1e-6 ? 0 : (v - mean) / sd));
}

/** The descriptor of a whole image (a printing's art), or of `rect` of it. */
export function artDescriptor(px: Pixels, rect: Rect = { x: 0, y: 0, width: px.width, height: px.height }): number[] {
  return grid(resample(px, rect), 0, 0, WORK_W, WORK_H);
}

// Crops tried inside the guide: [size, x positions, y positions] (positions as a
// fraction of the leftover room: 0 = left/top, 1 = right/bottom).
const RAW_CROPS: Array<[number, number[], number[]]> = [
  [1, [0.5], [0.5]],
  [0.92, [0, 0.5, 1], [0, 0.5, 1]],
  [0.84, [0, 0.25, 0.5, 0.75, 1], [0, 0.25, 0.5, 0.75, 1]],
  [0.78, [0, 0.25, 0.5, 0.75, 1], [0, 0.25, 0.5, 0.75, 1]],
];
// In a slab the card is about two thirds of the guide's width, below the label.
const SLAB_CROPS: Array<[number, number[], number[]]> = [0.76, 0.72, 0.68, 0.64, 0.6].map((s) => [s, [0.25, 0.5, 0.75], [0.5, 0.75, 1]]);

/** Descriptors of the crops of the guide `rect` to compare (raw card, or card in a slab). */
export function scanDescriptors(px: Pixels, rect: Rect, slab = false): number[][] {
  const work = resample(px, rect);
  const out: number[][] = [];
  for (const [s, xs, ys] of slab ? SLAB_CROPS : RAW_CROPS) {
    const cw = WORK_W * s;
    const ch = WORK_H * s;
    for (const fy of ys) for (const fx of xs) out.push(grid(work, (WORK_W - cw) * fx, (WORK_H - ch) * fy, cw, ch));
  }
  return out;
}

/** Mean squared difference of two descriptors: 0 for the same picture, about 2 for unrelated ones. */
export function descriptorDistance(a: readonly number[], b: readonly number[]): number {
  let sum = 0;
  for (let i = 0; i < a.length; i++) sum += (a[i] - b[i]) ** 2;
  return sum / a.length;
}

export interface ArtReference {
  printing: string;
  /** Null when the art couldn't be loaded. */
  descriptor: number[] | null;
}

export interface ArtPick {
  /** The closest printing (the first of its art), or null when nothing could be compared. */
  printing: string | null;
  /** Whether it is safe to add without asking. */
  confident: boolean;
}

/**
 * Picks the printing whose art the scan shows. `references` are the card's
 * printings in printing order (standard art first). Confident only when every
 * art could be compared, the best is close enough and clearly closer than any
 * other art. When it isn't clearly closer than the standard art, the standard
 * art is the guess. A card with one printing needs no picture at all.
 */
export function pickArt(references: readonly ArtReference[], scans: readonly number[][]): ArtPick {
  if (references.length === 1) return { printing: references[0].printing, confident: true };
  const known = references.filter((r): r is { printing: string; descriptor: number[] } => r.descriptor !== null);
  if (known.length === 0 || scans.length === 0) return { printing: null, confident: false };
  const scored = known.map((r) => ({ ref: r, d: Math.min(...scans.map((s) => descriptorDistance(s, r.descriptor))) }));
  const best = scored.reduce((a, b) => (b.d < a.d ? b : a));
  const sameArt = (r: { descriptor: number[] }) => descriptorDistance(r.descriptor, best.ref.descriptor) <= SAME_ART;
  // The first printing (in order) with the best art: the standard art over its reprints.
  const closest = known.find(sameArt)!.printing;
  const others = scored.filter((s) => !sameArt(s.ref));
  const second = others.length ? Math.min(...others.map((s) => s.d)) : Infinity;
  const confident = known.length === references.length && best.d <= MAX_DISTANCE && second - best.d >= MIN_MARGIN;
  const standard = scored[0];
  const printing = !confident && standard.ref.printing === references[0].printing && standard.d - best.d < MIN_MARGIN ? standard.ref.printing : closest;
  return { printing, confident };
}

// --- Another copy of the same card -----------------------------------------

/** A picture of the guide for `CopyWatch`: its middle, and crops around it that allow for a small move. */
export interface WatchView {
  middle: number[];
  crops: number[][];
}

const WATCH_SIZE = 0.7;
const WATCH_SIZES = [0.64, 0.7, 0.76];
const WATCH_POSITIONS = [0, 0.25, 0.5, 0.75, 1];

/** The guide `rect` of a camera picture, for `CopyWatch`. */
export function watchView(px: Pixels, rect: Rect): WatchView {
  const work = resample(px, rect);
  const crop = (s: number, fx: number, fy: number) => grid(work, WORK_W * (1 - s) * fx, WORK_H * (1 - s) * fy, WORK_W * s, WORK_H * s);
  return {
    middle: crop(WATCH_SIZE, 0.5, 0.5),
    crops: WATCH_SIZES.flatMap((s) => WATCH_POSITIONS.flatMap((fy) => WATCH_POSITIONS.map((fx) => crop(s, fx, fy)))),
  };
}

/** How different a picture is from an earlier one, allowing for a small move. */
export function watchDistance(earlier: WatchView, now: WatchView): number {
  return Math.min(...now.crops.map((c) => descriptorDistance(earlier.middle, c)));
}

/** A picture further than this from the card's no longer shows it: a hand or another card is over it. */
const WATCH_AWAY = 0.6;
/** So different that one picture is enough. */
const WATCH_GONE = 1;
/** A picture at most this far shows the card again. On real footage a hand's shadow gives up to 0.51, a card dropped on top 1.2 or more. */
const WATCH_BACK = 0.42;
/** Two pictures in a row at most this far apart: nothing moves. */
const WATCH_STILL = 0.15;
/** Pictures (one per 0.05 s or so) in a row that decide the card went, or came back. */
const WATCH_COUNT = 2;
/** Still pictures of something else until that becomes the picture to watch. */
const WATCH_RESTART = 15;

/**
 * Notices the next copy of a card put on top of (or in place of) the last one.
 * Its number never leaves the view for long, but the picture tells: the card is
 * covered, then the same picture is back and still. `see` gets a picture about
 * every 0.05 s, more often than text can be read.
 */
export class CopyWatch {
  private card: WatchView | null = null;
  private last: WatchView | null = null;
  private away = false;
  private streak = 0;
  private still = 0;

  /** Watches a new card, from the next still picture on. */
  restart(): void {
    this.card = null;
    this.away = false;
    this.streak = 0;
    this.still = 0;
  }

  /** The next picture; true when another copy of the card has come. */
  see(now: WatchView): boolean {
    const isStill = this.last !== null && watchDistance(this.last, now) <= WATCH_STILL;
    this.last = now;
    if (this.card === null) {
      if (isStill) this.card = now;
      return false;
    }
    const distance = watchDistance(this.card, now);
    if (!this.away) {
      this.streak = distance > WATCH_AWAY ? this.streak + 1 : 0;
      if (this.streak >= WATCH_COUNT || distance > WATCH_GONE) {
        this.away = true;
        this.streak = 0;
        this.still = 0;
      }
      return false;
    }
    this.still = isStill ? this.still + 1 : 0;
    this.streak = isStill && distance <= WATCH_BACK ? this.streak + 1 : 0;
    if (this.streak >= WATCH_COUNT) {
      this.away = false;
      this.streak = 0;
      return true;
    }
    // Something else stays (the card was moved, or the first picture had a hand in it): watch that.
    if (this.still >= WATCH_RESTART) {
      this.restart();
      this.card = now;
    }
    return false;
  }
}
