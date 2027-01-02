import { oklchToHex } from "./coverColor";

export type CoverTone = { hue: number; chroma: number };

export const TONE_EDGE = 24;
export const NEUTRAL: CoverTone = { hue: 0, chroma: 0 };

const BINS = 36;
const COLOURFUL = 0.03;
const ENOUGH = 0.05;
const ROOM_CHROMA = 0.07;
const DARK_ROOM = 0.32;
const LIGHT_ROOM = 0.94;

function decode(channel: number): number {
  const value = channel / 255;
  return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
}

function opponents(red: number, green: number, blue: number) {
  const r = decode(red);
  const g = decode(green);
  const b = decode(blue);
  const l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
  const m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
  const s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
  return {
    a: 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
    b: 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
  };
}

export function coverTone(pixels: ArrayLike<number>): CoverTone {
  const bins = Array.from({ length: BINS }, () => ({ a: 0, b: 0, count: 0 }));
  const total = pixels.length / 4;
  let colourful = 0;
  for (let at = 0; at < pixels.length; at += 4) {
    if (pixels[at + 3] < 128) continue;
    const { a, b } = opponents(pixels[at], pixels[at + 1], pixels[at + 2]);
    if (Math.hypot(a, b) < COLOURFUL) continue;
    const turn = (Math.atan2(b, a) / (2 * Math.PI) + 1) % 1;
    const bin = bins[Math.min(BINS - 1, Math.floor(turn * BINS))];
    bin.a += a;
    bin.b += b;
    bin.count += 1;
    colourful += 1;
  }
  if (colourful < total * ENOUGH) return NEUTRAL;
  let best = { a: 0, b: 0, count: 1 };
  for (let at = 0; at < BINS; at += 1) {
    const window = { a: 0, b: 0, count: 0 };
    for (const near of [at + BINS - 1, at, at + 1]) {
      const bin = bins[near % BINS];
      window.a += bin.a;
      window.b += bin.b;
      window.count += bin.count;
    }
    if (Math.hypot(window.a, window.b) > Math.hypot(best.a, best.b))
      best = window;
  }
  return {
    hue: ((Math.atan2(best.b, best.a) * 180) / Math.PI + 360) % 360,
    chroma: Math.hypot(best.a, best.b) / best.count,
  };
}

export function roomColours({ hue, chroma }: CoverTone) {
  const room = Math.min(ROOM_CHROMA, chroma);
  return {
    dark: oklchToHex(DARK_ROOM, room, hue),
    light: oklchToHex(LIGHT_ROOM, room / 2, hue),
  };
}

export function imageTone(image: HTMLImageElement): CoverTone | null {
  const canvas = document.createElement("canvas");
  canvas.width = TONE_EDGE;
  canvas.height = TONE_EDGE;
  const context = canvas.getContext("2d", { willReadFrequently: true });
  if (!context) return null;
  context.drawImage(image, 0, 0, TONE_EDGE, TONE_EDGE);
  return coverTone(context.getImageData(0, 0, TONE_EDGE, TONE_EDGE).data);
}
