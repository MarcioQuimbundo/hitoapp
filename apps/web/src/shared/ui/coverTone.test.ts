import { expect, test } from "vitest";
import { contrast, tokens } from "../../test/css";
import { NEUTRAL, coverTone, roomColours } from "./coverTone";

function cover(...parts: [count: number, rgb: [number, number, number]][]) {
  return parts.flatMap(([count, rgb]) =>
    Array.from({ length: count }, () => [...rgb, 255]).flat(),
  );
}

test("the colour covering most of the picture wins over its border and details", () => {
  const tone = coverTone(
    cover(
      [200, [255, 255, 255]],
      [300, [180, 40, 30]],
      [76, [20, 90, 200]],
    ),
  );
  expect(tone.hue).toBeGreaterThan(20);
  expect(tone.hue).toBeLessThan(40);
  expect(tone.chroma).toBeGreaterThan(0.1);
});

test("a hue on both sides of red's zero point counts as one colour", () => {
  const tone = coverTone(
    cover([150, [200, 60, 130]], [150, [200, 60, 100]], [200, [40, 90, 200]]),
  );
  expect(Math.min(tone.hue, 360 - tone.hue)).toBeLessThan(20);
});

test("a grey cover, or one with only a speck of colour, stays neutral", () => {
  expect(coverTone(cover([576, [90, 90, 90]]))).toEqual(NEUTRAL);
  expect(
    coverTone(cover([560, [10, 10, 10]], [16, [250, 20, 20]])),
  ).toEqual(NEUTRAL);
  expect(coverTone([])).toEqual(NEUTRAL);
});

test("see-through parts are ignored", () => {
  const clear = Array.from({ length: 200 }, () => [0, 200, 0, 0]).flat();
  const tone = coverTone([...clear, ...cover([100, [30, 60, 200]])]);
  expect(tone.hue).toBeGreaterThan(240);
  expect(tone.hue).toBeLessThan(290);
});

test("text keeps 4.5:1 on the room in every hue and both schemes", () => {
  const { light, dark } = tokens();
  for (let hue = 0; hue < 360; hue += 5) {
    const room = roomColours({ hue, chroma: 0.3 });
    for (const text of ["--ink", "--ink-soft", "--muted"]) {
      expect(contrast(dark[text], room.dark)).toBeGreaterThanOrEqual(4.5);
      expect(contrast(light[text], room.light)).toBeGreaterThanOrEqual(4.5);
    }
  }
});
