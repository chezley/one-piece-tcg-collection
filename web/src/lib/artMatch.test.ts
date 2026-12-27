import { describe, expect, it } from 'vitest';
import { artDescriptor, descriptorDistance, guideRect, pickArt, scanDescriptors, type Pixels } from './artMatch';

// Same cases as OnePieceTCGTests/ArtMatchTests.swift and android/.../domain/ArtMatchTest.kt.

/** Test arts, 60 × 84 pixels: tiles of 6 × 6 in made-up colours. */
function art(kind: number, x: number, y: number): [number, number, number] {
  const tile = Math.floor(x / 6) * 7 + Math.floor(y / 6) * 13;
  const shade = (n: number) => (((tile + n) * (tile + 3 * kind + n)) % 11) * 23;
  return [shade(1), shade(2 + kind), shade(5)];
}

function image(width: number, height: number, color: (x: number, y: number) => [number, number, number]): Pixels {
  const data: number[] = [];
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      const [r, g, b] = color(x, y);
      data.push(Math.round(r), Math.round(g), Math.round(b), 255);
    }
  }
  return { data, width, height };
}

const ART_W = 60;
const ART_H = 84;
const reference = (kind: number) => artDescriptor(image(ART_W, ART_H, (x, y) => art(kind, x, y)));

/** A camera frame 72 × 100: the art 2 px off the guide's centre, dimmer, on a grey background. */
function cameraFrame(kind: number): Pixels {
  return image(72, 100, (x, y) => {
    const ax = x - 8;
    const ay = y - 10;
    if (ax < 0 || ay < 0 || ax >= ART_W || ay >= ART_H) return [90, 90, 90];
    const [r, g, b] = art(kind, ax, ay);
    return [r * 0.7 + 20, g * 0.7 + 20, b * 0.7 + 20];
  });
}
const GUIDE = { x: 6, y: 8, width: 60, height: 84 };

describe('artMatch', () => {
  it('maps the on-screen guide into the camera frame', () => {
    const same = guideRect(720, 960, 300, 400);
    expect(same.x).toBeCloseTo(86.4, 6);
    expect(same.y).toBeCloseTo(96, 6);
    expect(same.width).toBeCloseTo(547.2, 6);
    expect(same.height).toBeCloseTo(768, 6);
    // A wider frame is cut off left and right.
    const wide = guideRect(1280, 960, 300, 400);
    expect(wide.x).toBeCloseTo(366.4, 6);
    expect(wide.y).toBeCloseTo(96, 6);
    expect(wide.width).toBeCloseTo(547.2, 6);
    expect(wide.height).toBeCloseTo(768, 6);
  });

  it('describes an image as normalised outlines', () => {
    const d = reference(0);
    expect(d).toHaveLength(26 * 38);
    expect(artDescriptor(image(30, 40, () => [120, 50, 200])).every((v) => v === 0)).toBe(true);
  });

  it('ignores lighting and tells different arts apart', () => {
    const lit = artDescriptor(image(ART_W, ART_H, (x, y) => art(1, x, y).map((v) => v * 0.6 + 40) as [number, number, number]));
    expect(descriptorDistance(reference(1), reference(1))).toBeCloseTo(0, 9);
    expect(descriptorDistance(reference(1), lit)).toBeLessThan(0.2);
    // Half of the card in deep shadow.
    const shaded = artDescriptor(image(ART_W, ART_H, (x, y) => art(1, x, y).map((v) => (x < 30 ? v : v * 0.35)) as [number, number, number]));
    expect(descriptorDistance(reference(1), shaded)).toBeLessThan(0.2);
    expect(descriptorDistance(reference(0), reference(1))).toBeGreaterThan(0.5);
    expect(descriptorDistance(reference(1), reference(2))).toBeGreaterThan(0.5);
  });

  it('tries 165 crops of a raw card and 174 of a slab', () => {
    const frame = cameraFrame(0);
    expect(scanDescriptors(frame, GUIDE)).toHaveLength(165);
    expect(scanDescriptors(frame, GUIDE, true)).toHaveLength(174);
  });

  it('picks the art in the camera frame', () => {
    const refs = [0, 1, 2].map((k) => ({ printing: `C_${k}`, descriptor: reference(k) }));
    for (const kind of [0, 1, 2]) {
      expect(pickArt(refs, scanDescriptors(cameraFrame(kind), GUIDE))).toEqual({ printing: `C_${kind}`, confident: true });
    }
  });

  it('picks the first printing of an art shared by a reprint', () => {
    const refs = [
      { printing: 'C', descriptor: reference(0) },
      { printing: 'C_p1', descriptor: reference(1) },
      { printing: 'C_r1', descriptor: reference(0) },
    ];
    expect(pickArt(refs, scanDescriptors(cameraFrame(0), GUIDE))).toEqual({ printing: 'C', confident: true });
  });

  it('asks when an art is missing, the picture is unclear, or there is nothing to compare', () => {
    const scans = scanDescriptors(cameraFrame(1), GUIDE);
    expect(pickArt([{ printing: 'C', descriptor: reference(0) }, { printing: 'C_p1', descriptor: reference(1) }, { printing: 'C_p2', descriptor: null }], scans)).toEqual({
      printing: 'C_p1',
      confident: false,
    });
    const blank = scanDescriptors(image(72, 100, () => [90, 90, 90]), GUIDE);
    expect(pickArt([{ printing: 'C', descriptor: reference(0) }, { printing: 'C_p1', descriptor: reference(1) }], blank).confident).toBe(false);
    expect(pickArt([{ printing: 'C', descriptor: null }, { printing: 'C_p1', descriptor: null }], scans)).toEqual({ printing: null, confident: false });
  });

  it('guesses the standard art when another is hardly closer', () => {
    // Two different arts, the second a little closer to the scan.
    const at = (angle: number) => [Math.SQRT2 * Math.cos(angle), Math.SQRT2 * Math.sin(angle)];
    const refs = [
      { printing: 'C', descriptor: at(0.8) },
      { printing: 'C_p1', descriptor: at(-0.78) },
    ];
    expect(pickArt(refs, [at(0)])).toEqual({ printing: 'C', confident: false });
    expect(pickArt([refs[1], refs[0]], [at(0)])).toEqual({ printing: 'C_p1', confident: false });
  });

  it('needs no picture for a card with one printing', () => {
    expect(pickArt([{ printing: 'C', descriptor: null }], [])).toEqual({ printing: 'C', confident: true });
  });
});
