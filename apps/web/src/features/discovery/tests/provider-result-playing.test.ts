import type { Schema } from "../../../shared/schema";
import { createElement, type ReactNode } from "react";
import { fireEvent, render, screen } from "@testing-library/react";
import { beforeEach, expect, test, vi } from "vitest";
import ProviderResults from "../components/ProviderResults";

const playback = vi.hoisted(() => ({
  view: { current: null as { id: string } | null, playing: false },
  toggle: vi.fn(async () => {}),
}));

vi.mock("@inertiajs/react", () => ({
  Link: ({ href, children, ...rest }: { href: string; children: ReactNode }) =>
    createElement("a", { href, ...rest }, children),
  router: { visit: vi.fn() },
}));

vi.mock("../../playback/components/PlaybackProvider", () => ({
  usePlayer: () => ({
    subscribe: () => () => {},
    snapshot: () => playback.view,
    toggle: playback.toggle,
  }),
}));

const saved: Schema<"Recording"> = {
  id: "saved",
  library_id: "lib",
  title: "Owned",
  artist: "Library artist",
  inherited_title: "Owned",
  inherited_artist: "Library artist",
  duration_ms: 1000,
  available: true,
  plays_from_services: true,
  liked: false,
};

function show() {
  const onSelect = vi.fn();
  render(
    createElement(ProviderResults, {
      items: [
        { id: "owned", title: "Owned", artist: "Artist" },
        { id: "other", title: "Other", artist: "Artist" },
      ],
      saved: new Map([["owned", saved]]),
      selections: [],
      pending: false,
      canPlay: true,
      service: "Music service",
      onSelect,
    }),
  );
  return onSelect;
}

beforeEach(() => {
  playback.view = { current: null, playing: false };
  playback.toggle.mockClear();
});

test("the playing result stays in the list and offers Pause", () => {
  playback.view = { current: { id: "saved" }, playing: true };
  const onSelect = show();
  const rows = screen.getAllByRole("listitem");
  expect(rows).toHaveLength(2);
  expect(rows[0].getAttribute("aria-current")).toBe("true");
  expect(rows[1].hasAttribute("aria-current")).toBe(false);
  fireEvent.click(screen.getByRole("button", { name: "Pause Owned" }));
  fireEvent.keyDown(rows[0], { key: "Enter" });
  expect(playback.toggle).toHaveBeenCalledTimes(2);
  expect(onSelect).not.toHaveBeenCalled();
});

test("a paused result resumes and every other result still starts", () => {
  playback.view = { current: { id: "saved" }, playing: false };
  const onSelect = show();
  expect(screen.queryByRole("button", { name: /^Pause/ })).toBeNull();
  fireEvent.click(screen.getByRole("button", { name: "Play Owned" }));
  expect(playback.toggle).toHaveBeenCalledOnce();
  fireEvent.click(screen.getByRole("button", { name: "Play Other" }));
  expect(onSelect).toHaveBeenCalledWith(
    expect.objectContaining({ id: "other" }),
    "play",
  );
});
