import { log } from "../../shared/log";
import type { Player } from "./model";

export const SLEEP_MINUTES = [15, 30, 45, 60];
export const FADE_MS = 30_000;
const FADE_STEP_MS = 500;

export type SleepChoice = { minutes: number } | "track" | null;

export class SleepTimer {
  private choice: SleepChoice = null;
  private endsAt = 0;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private fade: { from: number; sent: Set<number> } | null = null;
  private listeners = new Set<() => void>();
  private release: (() => void) | null = null;

  constructor(
    private player: Player,
    private now: () => number = () => performance.now(),
  ) {}

  snapshot = () => this.choice;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };

  minutesLeft() {
    if (!this.choice || this.choice === "track") return null;
    return Math.max(1, Math.ceil((this.endsAt - this.now()) / 60_000));
  }

  start(choice: Exclude<SleepChoice, null>) {
    this.clear();
    if (choice === "track") {
      this.player.stopAfterCurrent(true);
      this.release = this.player.subscribe(() => {
        if (this.player.queueSnapshot().total === 0) this.cancel();
        else if (!this.player.snapshot().stopAfterCurrent) this.finish("track");
      });
    } else {
      this.endsAt = this.now() + choice.minutes * 60_000;
      this.schedule();
    }
    log.info("playback.sleep_started", {
      mode: choice === "track" ? "track" : "minutes",
      ...(choice === "track" ? {} : { count: choice.minutes }),
    });
    this.choose(choice);
  }

  cancel() {
    if (!this.choice) return;
    this.clear();
    log.info("playback.sleep_cancelled");
    this.choose(null);
  }

  close() {
    clearTimeout(this.timer);
    this.release?.();
    this.release = null;
    this.fade = null;
    this.choice = null;
  }

  private clear() {
    clearTimeout(this.timer);
    this.release?.();
    this.release = null;
    this.restoreVolume();
    if (this.choice === "track") this.player.stopAfterCurrent(false);
  }

  private schedule() {
    const left = this.endsAt - this.now();
    this.timer = setTimeout(
      () => this.step(),
      left > FADE_MS ? left - FADE_MS : FADE_STEP_MS,
    );
  }

  private step() {
    const left = this.endsAt - this.now();
    if (left <= 0) {
      void this.sleep();
      return;
    }
    if (left <= FADE_MS) this.lower(left / FADE_MS);
    this.schedule();
  }

  private lower(share: number) {
    const volume = this.player.snapshot().volume;
    if (!this.fade?.sent.has(volume))
      this.fade = { from: volume, sent: new Set([volume]) };
    const lowered = Math.round(this.fade.from * share * 1000) / 1000;
    this.fade.sent.add(lowered);
    this.player.volume(lowered);
  }

  private async sleep() {
    const state = this.player.snapshot();
    if (state.desiredPlaying ?? state.playing)
      await this.player.setPlaying(false);
    if (!this.choice) return;
    this.restoreVolume();
    this.finish("minutes");
  }

  private restoreVolume() {
    const fade = this.fade;
    this.fade = null;
    if (fade?.sent.has(this.player.snapshot().volume))
      this.player.volume(fade.from);
  }

  private finish(mode: "track" | "minutes") {
    this.release?.();
    this.release = null;
    log.info("playback.sleep_finished", { mode });
    this.choose(null);
  }

  private choose(choice: SleepChoice) {
    this.choice = choice;
    this.listeners.forEach((listener) => listener());
  }
}
