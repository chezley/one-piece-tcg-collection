import { describe, expect, it } from 'vitest';
import { artDescriptor, descriptorDistance, guideRect, pickArt, scanDescriptors, type Pixels } from './artMatch';

// Same cases as OnePieceTCGTests/ArtMatchTests.swift and android/.../domain/ArtMatchTest.kt.

/** Test arts, 60 × 84 pixels. */
function art(kind: number, x: number, y: number): [number, number, number] {
  switch (kind) {
    case 0:
      return [(x * 4) % 256, (y * 3) % 256, 128];
    case 1:
      return [255 - y * 3, 60, (x * 4) % 256];
    default:
      return [(Math.floor(x / 10) + Math.floor(y / 10)) % 2 === 1 ? 220 : 30, 100, ((x + y) * 2) % 256];
  }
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

  it('describes an image as an 8 × 11 grid of normalised colours', () => {
    const d = reference(0);
    expect(d).toHaveLength(8 * 11 * 2);
    expect(artDescriptor(image(30, 40, () => [120, 50, 200])).every((v) => v === 0)).toBe(true);
  });

  it('ignores lighting and tells different arts apart', () => {
    const lit = artDescriptor(image(ART_W, ART_H, (x, y) => art(1, x, y).map((v) => v * 0.6 + 40) as [number, number, number]));
    expect(descriptorDistance(reference(1), reference(1))).toBe(0);
    expect(descriptorDistance(reference(1), lit)).toBeLessThan(0.05);
    // Half of the card in deep shadow.
    const shaded = artDescriptor(image(ART_W, ART_H, (x, y) => art(1, x, y).map((v) => (x < 30 ? v : v * 0.35)) as [number, number, number]));
    expect(descriptorDistance(reference(1), shaded)).toBeLessThan(0.05);
    expect(descriptorDistance(reference(0), reference(1))).toBeGreaterThan(0.5);
    expect(descriptorDistance(reference(1), reference(2))).toBeGreaterThan(0.5);
  });

  it('tries 60 crops of a raw card and 45 of a slab', () => {
    const frame = cameraFrame(0);
    expect(scanDescriptors(frame, GUIDE)).toHaveLength(60);
    expect(scanDescriptors(frame, GUIDE, true)).toHaveLength(45);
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
    const at = (d: number) => [Math.sqrt(d)];
    const refs = [
      { printing: 'C', descriptor: at(0.81) },
      { printing: 'C_p1', descriptor: at(0.75).map((v) => -v) },
    ];
    expect(pickArt(refs, [[0]])).toEqual({ printing: 'C', confident: false });
    expect(pickArt([refs[1], refs[0]], [[0]])).toEqual({ printing: 'C_p1', confident: false });
  });

  it('needs no picture for a card with one printing', () => {
    expect(pickArt([{ printing: 'C', descriptor: null }], [])).toEqual({ printing: 'C', confident: true });
  });
});
