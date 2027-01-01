import type { ArtworkKind } from "./artworkRetrieval";

export type CoverSize = "small" | "medium" | "large";

const collections: Record<ArtworkKind, string> = {
  playlist: "playlists",
  release: "releases",
  recording: "recordings",
};

export function coverUrl(
  kind: ArtworkKind,
  id: string,
  size: CoverSize,
  revision = 0,
) {
  const query = new URLSearchParams({ size });
  if (revision > 0) query.set("v", String(revision));
  return `/api/v1/${collections[kind]}/${encodeURIComponent(id)}/artwork?${query}`;
}
