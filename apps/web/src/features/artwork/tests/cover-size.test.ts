import { act, cleanup, render } from "@testing-library/react";
import { createElement } from "react";
import { afterEach, expect, test } from "vitest";
import { invalidate } from "../../../shared/invalidation";
import { coverUrl } from "../api/coverUrl";
import Artwork from "../components/Artwork";
import { ArtworkProvider } from "../components/ArtworkProvider";

afterEach(cleanup);

test("a cover address names its collection, size and later revisions", () => {
  expect(coverUrl("recording", "a/b", "small")).toBe(
    "/api/v1/recordings/a%2Fb/artwork?size=small",
  );
  expect(coverUrl("release", "r", "large", 2)).toBe(
    "/api/v1/releases/r/artwork?size=large&v=2",
  );
});

test("a screen asks for the size it shows and for a changed cover again", async () => {
  const { container } = render(
    createElement(ArtworkProvider, {
      account: "alice",
      children: [
        createElement(Artwork, { key: "tile", playlistId: "mix" }),
        createElement(Artwork, {
          key: "row",
          playlistId: "mix",
          size: "small",
        }),
      ],
    }),
  );
  const shown = () =>
    [...container.querySelectorAll("img")].map((image) =>
      image.getAttribute("src"),
    );
  expect(shown()).toEqual([
    "/api/v1/playlists/mix/artwork?size=medium",
    "/api/v1/playlists/mix/artwork?size=small",
  ]);
  await act(async () => invalidate("artwork", "playlist:mix"));
  for (const address of shown()) expect(address).toMatch(/&v=\d+$/);
});
