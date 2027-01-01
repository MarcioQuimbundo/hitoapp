import { afterEach, beforeEach, expect, test, vi } from "vitest";
import type { Player } from "../model";
import { SleepTimer } from "../sleepTimer";

beforeEach(() => vi.useFakeTimers());
afterEach(() => vi.useRealTimers());

const MINUTE = 60_000;

function setup(volume = 0.8) {
  const listeners = new Set<() => void>();
  const state = {
    playing: true,
    volume,
    stopAfterCurrent: false,
    total: 3,
  };
  const change = (patch: Partial<typeof state>) => {
    Object.assign(state, patch);
    listeners.forEach((listener) => listener());
  };
  const player = {
    snapshot: () => state,
    queueSnapshot: () => ({ total: state.total }),
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    setPlaying: vi.fn(async (playing: boolean) => change({ playing })),
    volume: vi.fn((value: number) => change({ volume: value })),
    stopAfterCurrent: (enabled: boolean) =>
      change({ stopAfterCurrent: enabled }),
  };
  const timer = new SleepTimer(player as unknown as Player, () => Date.now());
  return { state, change, player, timer };
}

test("the music fades over the last half minute, stops and gets its volume back", async () => {
  const { state, player, timer } = setup();
  timer.start({ minutes: 15 });
  expect(timer.minutesLeft()).toBe(15);
  await vi.advanceTimersByTimeAsync(14 * MINUTE + 29_000);
  expect(timer.minutesLeft()).toBe(1);
  expect(player.volume).not.toHaveBeenCalled();
  await vi.advanceTimersByTimeAsync(16_000);
  expect(state.volume).toBeGreaterThan(0.35);
  expect(state.volume).toBeLessThan(0.45);
  expect(state.playing).toBe(true);
  await vi.advanceTimersByTimeAsync(16_000);
  expect(state).toMatchObject({ playing: false, volume: 0.8 });
  expect(timer.snapshot()).toBeNull();
  expect(vi.getTimerCount()).toBe(0);
});

test("turning the timer off during the fade brings the volume back and keeps playing", async () => {
  const { state, timer } = setup();
  timer.start({ minutes: 15 });
  await vi.advanceTimersByTimeAsync(14.75 * MINUTE);
  expect(state.volume).toBeLessThan(0.8);
  timer.cancel();
  await vi.advanceTimersByTimeAsync(MINUTE);
  expect(state).toMatchObject({ playing: true, volume: 0.8 });
});

test("a volume the listener chooses during the fade is the one kept", async () => {
  const { state, change, timer } = setup();
  timer.start({ minutes: 15 });
  await vi.advanceTimersByTimeAsync(14.75 * MINUTE);
  change({ volume: 0.33 });
  await vi.advanceTimersByTimeAsync(MINUTE);
  expect(state).toMatchObject({ playing: false, volume: 0.33 });
});

test("a new choice replaces the earlier one", async () => {
  const { state, timer } = setup();
  timer.start({ minutes: 15 });
  timer.start({ minutes: 60 });
  await vi.advanceTimersByTimeAsync(20 * MINUTE);
  expect(state.playing).toBe(true);
  timer.start("track");
  expect(state.stopAfterCurrent).toBe(true);
  timer.start({ minutes: 30 });
  expect(state.stopAfterCurrent).toBe(false);
});

test("stopping after the track ends with the player, or with an emptied queue", () => {
  const { state, change, timer } = setup();
  timer.start("track");
  expect(timer.minutesLeft()).toBeNull();
  change({ stopAfterCurrent: false, playing: false });
  expect(timer.snapshot()).toBeNull();
  timer.start("track");
  change({ total: 0 });
  expect(timer.snapshot()).toBeNull();
  expect(state.stopAfterCurrent).toBe(false);
});

test("an already paused player is left alone when the time is up", async () => {
  const { state, player, timer } = setup();
  timer.start({ minutes: 15 });
  state.playing = false;
  await vi.advanceTimersByTimeAsync(16 * MINUTE);
  expect(player.setPlaying).not.toHaveBeenCalled();
  expect(state.volume).toBe(0.8);
  expect(timer.snapshot()).toBeNull();
});
