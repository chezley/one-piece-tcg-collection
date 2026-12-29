// Picks the art (printing) of a scanned card by comparing the camera picture with
// each printing's art. Same logic as OnePieceTCG/OnePieceTCG/Catalog/ArtMatch.swift
// on iOS and android/app/src/main/java/com/chezley/onepiecetcg/domain/ArtMatch.kt on
// Android: change them together, and keep artMatch.test.ts, ArtMatchTests.swift
// and ArtMatchTest.kt on the same cases.
//
// Once the scanner has read a card number (cardScan.ts), only that card's
// printings are candidates. Images are compared by their outlines: each becomes a
// 32 × 44 grid of how much lighter or darker every cell is than the cells around
// it. Brightness and colour drop out, so shadows, a light stripe, or a coloured
// box around the card matter little. The camera picture is cropped to the
// on-screen card guide, tried at a few sizes and many positions (the card is
// rarely exactly in the guide; in a slab it is smaller and lower), and the
// closest printing wins — but only when it is clearly closer than any other art.
// Otherwise the scanner asks. Reprints usually share an art: printings whose
// arts are nearly identical count as one, and the first of them is picked.
//
// Thresholds were tuned on screen recordings of the iOS scanner in poor light.

/** The card guide drawn on the camera view: inset from the view's edges by these fractions. */
export const GUIDE_INSET_X = 0.12;
export const GUIDE_INSET_Y = 0.1;

/** Pick only when the best art is at most this far … */
export const MAX_DISTANCE = 0.8;
/** … and at least this much closer than the next different art. */
export const MIN_MARGIN = 0.08;
/** Printings whose arts are this close are the same art (a reprint). */
export const SAME_ART = 0.25;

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

/** Sums of red, green and blue over everything above and left of each pixel, so the mean of any rectangle is quick to get. */
interface Sums {
  width: number;
  height: number;
  /** (width + 1) × (height + 1) × 3. */
  data: Float64Array;
}

/** Averages a rectangle of the pixels down to `w` × `h` and sums it up. */
function resample(px: Pixels, r: Rect, w: number, h: number): Sums {
  const row = (w + 1) * 3;
  const data = new Float64Array(row * (h + 1));
  for (let oy = 0; oy < h; oy++) {
    const y0 = Math.max(0, Math.floor(r.y + (r.height * oy) / h));
    const y1 = Math.min(px.height, Math.max(y0 + 1, Math.ceil(r.y + (r.height * (oy + 1)) / h)));
    for (let ox = 0; ox < w; ox++) {
      const x0 = Math.max(0, Math.floor(r.x + (r.width * ox) / w));
      const x1 = Math.min(px.width, Math.max(x0 + 1, Math.ceil(r.x + (r.width * (ox + 1)) / w)));
      let red = 0;
      let green = 0;
      let blue = 0;
      for (let y = y0; y < y1; y++) {
        for (let x = x0; x < x1; x++) {
          const i = (y * px.width + x) * 4;
          red += px.data[i];
          green += px.data[i + 1];
          blue += px.data[i + 2];
        }
      }
      const n = Math.max(1, Math.max(0, y1 - y0) * Math.max(0, x1 - x0));
      const o = (oy + 1) * row + (ox + 1) * 3;
      data[o] = red / n + data[o - 3] + data[o - row] - data[o - row - 3];
      data[o + 1] = green / n + data[o - 2] + data[o - row + 1] - data[o - row - 2];
      data[o + 2] = blue / n + data[o - 1] + data[o - row + 2] - data[o - row - 1];
    }
  }
  return { width: w, height: h, data };
}

/** Average red, green and blue of each cell of a `cols` × `rows` grid over a crop, cell after cell. */
function cells(sums: Sums, cx: number, cy: number, cw: number, ch: number, cols: number, rows: number): Float64Array {
  const { width, height, data } = sums;
  const row = (width + 1) * 3;
  // The sums at the grid's corners, between pixels in proportion.
  const corners = new Float64Array((cols + 1) * (rows + 1) * 3);
  let k = 0;
  for (let gy = 0; gy <= rows; gy++) {
    const y = Math.min(height, Math.max(0, cy + (ch * gy) / rows));
    const y0 = Math.min(height - 1, Math.floor(y));
    const fy = y - y0;
    for (let gx = 0; gx <= cols; gx++) {
      const x = Math.min(width, Math.max(0, cx + (cw * gx) / cols));
      const x0 = Math.min(width - 1, Math.floor(x));
      const fx = x - x0;
      const o = y0 * row + x0 * 3;
      for (let c = 0; c < 3; c++) {
        corners[k++] =
          (data[o + c] * (1 - fx) + data[o + 3 + c] * fx) * (1 - fy) + (data[o + row + c] * (1 - fx) + data[o + row + 3 + c] * fx) * fy;
      }
    }
  }
  const area = ((cw / cols) * ch) / rows;
  const stride = (cols + 1) * 3;
  const out = new Float64Array(cols * rows * 3);
  for (let gy = 0; gy < rows; gy++) {
    for (let gx = 0; gx < cols; gx++) {
      for (let c = 0; c < 3; c++) {
        const o = gy * stride + gx * 3 + c;
        out[(gy * cols + gx) * 3 + c] = (corners[o] + corners[o + stride + 3] - corners[o + 3] - corners[o + stride]) / area;
      }
    }
  }
  return out;
}

/** Cells around a cell it is compared with, each way. */
const AROUND = 3;
/** Added to the spread around a cell, so the noise of plain parts stays small. */
const PLAIN = 4;

/** How much lighter or darker each cell is than those around it, without the outer `border` cells; mean 0, spread 1. */
function outlines(rgb: Float64Array, cols: number, rows: number, border: number): number[] {
  const w = cols + 1;
  const sum = new Float64Array(w * (rows + 1));
  const squares = new Float64Array(w * (rows + 1));
  const grey = new Float64Array(cols * rows);
  for (let y = 0; y < rows; y++) {
    for (let x = 0; x < cols; x++) {
      const i = y * cols + x;
      const v = (rgb[i * 3] + rgb[i * 3 + 1] + rgb[i * 3 + 2]) / 3;
      grey[i] = v;
      const o = (y + 1) * w + x + 1;
      sum[o] = v + sum[o - 1] + sum[o - w] - sum[o - w - 1];
      squares[o] = v * v + squares[o - 1] + squares[o - w] - squares[o - w - 1];
    }
  }
  const out: number[] = [];
  for (let y = border; y < rows - border; y++) {
    const y0 = Math.max(0, y - AROUND) * w;
    const y1 = Math.min(rows, y + AROUND + 1) * w;
    for (let x = border; x < cols - border; x++) {
      const x0 = Math.max(0, x - AROUND);
      const x1 = Math.min(cols, x + AROUND + 1);
      const n = ((y1 - y0) / w) * (x1 - x0);
      const mean = (sum[y1 + x1] - sum[y0 + x1] - sum[y1 + x0] + sum[y0 + x0]) / n;
      const square = (squares[y1 + x1] - squares[y0 + x1] - squares[y1 + x0] + squares[y0 + x0]) / n;
      out.push((grey[y * cols + x] - mean) / (Math.sqrt(Math.max(0, square - mean * mean)) + PLAIN));
    }
  }
  return normalized(out);
}

/** Mean 0, spread 1; a plain picture (no spread but rounding) stays flat. */
function normalized(values: number[]): number[] {
  let sum = 0;
  for (const v of values) sum += v;
  const mean = sum / values.length;
  let squares = 0;
  for (const v of values) squares += (v - mean) * (v - mean);
  const sd = Math.sqrt(squares / values.length);
  return values.map((v) => (sd < 1e-6 ? 0 : (v - mean) / sd));
}

/** The guide or art is first averaged down to this size (about the card's 63:88 shape). */
const WORK_W = 96;
const WORK_H = 132;
const COLS = 32;
const ROWS = 44;
/** The card's edge and what's around it don't count. */
const BORDER = 3;

const artCrop = (work: Sums, x: number, y: number, w: number, h: number) => outlines(cells(work, x, y, w, h, COLS, ROWS), COLS, ROWS, BORDER);

/** The descriptor of a whole image (a printing's art), or of `rect` of it. */
export function artDescriptor(px: Pixels, rect: Rect = { x: 0, y: 0, width: px.width, height: px.height }): number[] {
  return artCrop(resample(px, rect, WORK_W, WORK_H), 0, 0, WORK_W, WORK_H);
}

/** Sizes of the crops tried inside the guide, and the part of the leftover room they are tried over (0 = left/top, 1 = right/bottom). */
const RAW_CROPS = { sizes: [1, 0.94, 0.88, 0.82, 0.76], x: [0, 1], y: [0, 1] };
// In a slab the card is about two thirds of the guide's width, below the label.
const SLAB_CROPS = { sizes: [0.78, 0.72, 0.66, 0.6], x: [0.25, 0.75], y: [0.5, 1] };
/** Crops of one size are about this far apart, as a part of the guide. */
const CROP_STEP = 0.03;

/** Descriptors of the crops of the guide `rect` to compare (raw card, or card in a slab). */
export function scanDescriptors(px: Pixels, rect: Rect, slab = false): number[][] {
  const work = resample(px, rect, WORK_W, WORK_H);
  const crops = slab ? SLAB_CROPS : RAW_CROPS;
  const out: number[][] = [];
  for (const s of crops.sizes) {
    const steps = Math.round(((1 - s) * (crops.x[1] - crops.x[0])) / CROP_STEP);
    const at = ([from, to]: number[], i: number) => (1 - s) * (steps === 0 ? (from + to) / 2 : from + ((to - from) * i) / steps);
    for (let iy = 0; iy <= steps; iy++) {
      for (let ix = 0; ix <= steps; ix++) out.push(artCrop(work, WORK_W * at(crops.x, ix), WORK_H * at(crops.y, iy), WORK_W * s, WORK_H * s));
    }
  }
  return out;
}

/** How different two descriptors are: 0 for the same picture, about 1 for unrelated ones. */
export function descriptorDistance(a: readonly number[], b: readonly number[]): number {
  let sum = 0;
  for (let i = 0; i < a.length; i++) sum += a[i] * b[i];
  return 1 - sum / a.length;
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

const GRID_W = 8;
const GRID_H = 11;
/** Added to each colour before taking shares: keeps the noise of nearly black cells small. */
const DARK = 8;

/** The shares of red and blue in the light of each cell of a coarse grid over a crop. */
function colours(work: Sums, x: number, y: number, w: number, h: number): number[] {
  const rgb = cells(work, x, y, w, h, GRID_W, GRID_H);
  const reds: number[] = [];
  const blues: number[] = [];
  for (let i = 0; i < rgb.length; i += 3) {
    const light = rgb[i] + rgb[i + 1] + rgb[i + 2] + 3 * DARK;
    reds.push((rgb[i] + DARK) / light);
    blues.push((rgb[i + 2] + DARK) / light);
  }
  return [...normalized(reds), ...normalized(blues)];
}

/** A picture of the guide for `CopyWatch`. */
export interface WatchView {
  /** The outlines of the whole guide: shows whether anything moved, even slightly. */
  rest: number[];
  /** The coarse colours of its middle, and of crops around it that allow for a small move. */
  middle: number[];
  crops: number[][];
}

const WATCH_W = 48;
const WATCH_H = 66;
const WATCH_SIZE = 0.7;
const WATCH_SIZES = [0.64, 0.7, 0.76];
const WATCH_POSITIONS = [0, 0.25, 0.5, 0.75, 1];

/** The guide `rect` of a camera picture, for `CopyWatch`. */
export function watchView(px: Pixels, rect: Rect): WatchView {
  const work = resample(px, rect, WATCH_W, WATCH_H);
  const crop = (s: number, fx: number, fy: number) => colours(work, WATCH_W * (1 - s) * fx, WATCH_H * (1 - s) * fy, WATCH_W * s, WATCH_H * s);
  return {
    rest: outlines(cells(work, 0, 0, WATCH_W, WATCH_H, WATCH_W, WATCH_H), WATCH_W, WATCH_H, 0),
    middle: crop(WATCH_SIZE, 0.5, 0.5),
    crops: WATCH_SIZES.flatMap((s) => WATCH_POSITIONS.flatMap((fy) => WATCH_POSITIONS.map((fx) => crop(s, fx, fy)))),
  };
}

/** How different a picture is from an earlier one, allowing for a small move: 0 the same, about 2 unrelated. */
export function watchDistance(earlier: WatchView, now: WatchView): number {
  let best = Infinity;
  for (const crop of now.crops) {
    let sum = 0;
    for (let i = 0; i < crop.length; i++) sum += (earlier.middle[i] - crop[i]) * (earlier.middle[i] - crop[i]);
    best = Math.min(best, sum / crop.length);
  }
  return best;
}

/** A picture further than this from the card's no longer shows it: a hand or another card is over it. */
const WATCH_AWAY = 0.55;
/** So different that one picture is enough when the phone is held by hand. */
const WATCH_GONE = 1;
/** A picture at most this far shows the card again. */
const WATCH_BACK = 0.42;
/** Two pictures in a row at most this far apart: nothing moves much. */
const WATCH_STILL = 0.15;
/** Pictures (one per 0.05 s or so) in a row that decide the card went, or came back. */
const WATCH_COUNT = 2;
/** Still pictures of something else until that becomes the picture to watch. */
const WATCH_RESTART = 15;
/**
 * Outlines at most this far apart: nothing moved at all. On real footage a card
 * lying still gives 0.01, also after a hand's shadow; another copy dropped on it 0.10 or more.
 */
const REST_SAME = 0.03;
/** The same while nothing came over it. */
const REST_FLICKER = 0.08;
/** Pictures in a row without any move: what lies there has come to rest. */
const REST_COUNT = 3;
/** Pictures a flicker may last. */
const REST_GAP = 10;
/** Pictures without a rest until the phone counts as held by hand. */
const REST_LOST = 100;
/** Something that came to rest at most this far from the card's picture is another copy; anything else must be read first. */
const WATCH_COPY = 0.5;
/** Resting pictures remembered: taking the top card off the pile shows the one before. */
const RESTS = 4;

/**
 * Notices the next copy of a card put on top of (or in place of) the last one.
 * Its number never leaves the view for long, but the picture tells. `see` gets a
 * picture about every 0.05 s, more often than text can be read.
 *
 * With the phone on a stand every card comes to rest, never exactly where the
 * last one did: the picture changed a lot and what rests there now lies differently.
 * A phone held by hand never rests: there the card is covered, then the same
 * picture is back.
 */
export class CopyWatch {
  private card: WatchView | null = null;
  private last: WatchView | null = null;
  private away = false;
  private streak = 0;
  private still = 0;
  /** What came to rest since the card counted, the latest last. */
  private rests: WatchView[] = [];
  private resting = 0;
  private sinceRest = 0;

  /** Watches a new card, from the next still picture on. */
  restart(): void {
    this.card = null;
    this.away = false;
    this.streak = 0;
    this.still = 0;
    this.rests = [];
    this.resting = 0;
    this.sinceRest = 0;
  }

  /** What rests there now was read as the same card. */
  accept(): void {
    this.card = this.rests[this.rests.length - 1] ?? this.card;
  }

  /** Whether what lies there came to rest and nothing happened since: nothing new can be in the picture. */
  get unchanged(): boolean {
    return this.rests.length > 0 && this.sinceRest < REST_GAP && !this.away;
  }

  /** The next picture: 'copy' when another copy of the card has come, 'other' when something has that looks different, 'moved' when what lay there was nudged. */
  see(now: WatchView): 'copy' | 'other' | 'moved' | null {
    const last = this.last;
    this.last = now;
    if (last === null) return null;
    this.resting = descriptorDistance(last.rest, now.rest) <= REST_SAME ? this.resting + 1 : 0;
    if (this.resting >= REST_COUNT) return this.rested(now);
    if (this.rests.length > 0) {
      if (++this.sinceRest < REST_LOST) {
        if (!this.away && this.card !== null && watchDistance(this.card, now) > WATCH_AWAY) this.away = true;
        return null;
      }
      this.rests = [];
    }
    return this.held(now, watchDistance(last, now) <= WATCH_STILL) ? 'copy' : null;
  }

  /** Something lies still. */
  private rested(now: WatchView): 'copy' | 'other' | 'moved' | null {
    this.sinceRest = 0;
    const first = this.rests.length === 0;
    // Without anything over it, a small change is only a flicker of the light or the focus.
    const same = this.away ? REST_SAME : REST_FLICKER;
    let known = this.rests.length - 1;
    while (known >= 0 && descriptorDistance(this.rests[known].rest, now.rest) > same) known--;
    const came = this.away && known < 0;
    this.away = false;
    this.streak = 0;
    this.still = 0;
    if (known >= 0) {
      // Nothing new, or the top card was taken off again. Follow slow changes of the light.
      this.rests = [...this.rests.slice(0, known), now];
      return null;
    }
    if (this.card === null) this.card = now;
    // Moved without anything coming over it: the phone or the card was nudged.
    this.rests = came || first ? [...this.rests, now].slice(-RESTS) : [now];
    if (!came) return first ? null : 'moved';
    if (watchDistance(this.card, now) > WATCH_COPY) return 'other';
    this.card = now;
    return 'copy';
  }

  /** The phone is held by hand; true when another copy has come. */
  private held(now: WatchView, isStill: boolean): boolean {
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
