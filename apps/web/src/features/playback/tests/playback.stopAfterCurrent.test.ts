import { afterEach, expect, test, vi } from "vitest";
import {
  QueueMedia,
  queueMediaOwner,
  queueTrack,
} from "../fixtures/browserQueueMedia";
import { Playback } from "../playback";

afterEach(() => vi.unstubAllGlobals());

function setup() {
  const audio = new QueueMedia();
  const owner = queueMediaOwner(audio);
  const player = new Playback(
    audio,
    async (id) => [{ id: `${id}-source`, ready: true }],
    undefined,
    owner,
  );
  const end = () => {
    audio.ended = true;
    audio.dispatchEvent(new Event("ended"));
  };
  return { audio, player, end };
}

test("the next track waits, paused, and plays when asked", async () => {
  const { audio, player, end } = setup();
  await player.playQueue([queueTrack("a"), queueTrack("b"), queueTrack("c")]);
  await vi.waitFor(() => expect(player.snapshot().playing).toBe(true));
  player.stopAfterCurrent(true);
  const heard = audio.played.length;
  end();
  await vi.waitFor(() => expect(player.snapshot().current?.id).toBe("b"));
  expect(player.snapshot()).toMatchObject({
    playing: false,
    loading: false,
    position: 0,
    stopAfterCurrent: false,
  });
  expect(player.queueSnapshot().currentIndex).toBe(1);
  expect(audio.played).toHaveLength(heard);
  await player.toggle();
  await vi.waitFor(() => expect(player.snapshot().playing).toBe(true));
  expect(player.snapshot().current?.id).toBe("b");
});

test("the last track stays selected at its start", async () => {
  const { player, end } = setup();
  await player.playQueue([queueTrack("a")]);
  await vi.waitFor(() => expect(player.snapshot().playing).toBe(true));
  player.stopAfterCurrent(true);
  end();
  await vi.waitFor(() => expect(player.snapshot().playing).toBe(false));
  expect(player.snapshot()).toMatchObject({
    current: { id: "a" },
    position: 0,
    stopAfterCurrent: false,
  });
});
