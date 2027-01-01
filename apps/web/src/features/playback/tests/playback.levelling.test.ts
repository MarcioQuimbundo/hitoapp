import { expect, test } from "vitest";

import { QueueMedia, queueTrack } from "../fixtures/browserQueueMedia";
import { levelledBy } from "../levelling";
import { Playback } from "../playback";

const gains: Record<string, number | undefined> = {
  loud: -20,
  quiet: 6,
  untagged: undefined,
};

function setup() {
  const media = new QueueMedia();
  const player = new Playback(media, async (id) => [
    { id, ready: true, gain_db: gains[id] },
  ]);
  return { media, player };
}

test("a loud track is turned down only while levelling is on", async () => {
  const { media, player } = setup();
  await player.playQueue([queueTrack("loud")]);
  expect(media.volume).toBe(1);
  player.levelVolume(true);
  expect(media.volume).toBeCloseTo(0.1);
  player.volume(0.5);
  expect(media.volume).toBeCloseTo(0.05);
  expect(player.snapshot().volume).toBe(0.5);
  player.levelVolume(false);
  expect(media.volume).toBe(0.5);
});

test("each track gets its own level and an untagged one keeps the chosen volume", async () => {
  const { media, player } = setup();
  player.levelVolume(true);
  await player.playQueue([
    queueTrack("loud"),
    queueTrack("untagged"),
    queueTrack("quiet"),
  ]);
  expect(media.volume).toBeCloseTo(0.1);
  await player.next();
  expect(media.volume).toBe(1);
  await player.next();
  expect(media.volume).toBe(1);
});

test("only a usable negative gain changes the level", () => {
  expect(levelledBy(-6.0206)).toBeCloseTo(0.5);
  for (const gain of [null, undefined, Number.NaN, 0, 3])
    expect(levelledBy(gain)).toBe(1);
});
