import { useSyncExternalStore } from "react";

const KEY = "hito:level-volume";
const CHANGED = "hito:level-volume-changed";
let sessionChoice: boolean | null = null;

export function levelsVolume() {
  if (sessionChoice !== null) return sessionChoice;
  try {
    return localStorage.getItem(KEY) === "on";
  } catch {
    return false;
  }
}

export function subscribeLevelling(notify: () => void) {
  const stored = (event: StorageEvent) => {
    if (event.key === KEY || event.key === null) {
      sessionChoice = null;
      notify();
    }
  };
  window.addEventListener(CHANGED, notify);
  window.addEventListener("storage", stored);
  return () => {
    window.removeEventListener(CHANGED, notify);
    window.removeEventListener("storage", stored);
  };
}

export function setLevelsVolume(enabled: boolean) {
  try {
    localStorage.setItem(KEY, enabled ? "on" : "off");
    sessionChoice = null;
  } catch {
    sessionChoice = enabled;
  }
  window.dispatchEvent(new Event(CHANGED));
}

export function useLevelsVolume() {
  return useSyncExternalStore(subscribeLevelling, levelsVolume);
}

export function levelledBy(gain: number | null | undefined) {
  return typeof gain === "number" && Number.isFinite(gain) && gain < 0
    ? 10 ** (gain / 20)
    : 1;
}
