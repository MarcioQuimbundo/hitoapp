import type { Schema } from "../../../shared/schema";

export type Shown = {
  recordings: ReadonlySet<string>;
  songs: ReadonlySet<string>;
};

export function unrepeated(
  results: Schema<"ServiceSearchResult">[],
  shown: Shown,
  kept: (id: string) => boolean,
): { items: Schema<"ServiceSearchResult">[]; shown: Shown } {
  const recordings = new Set(shown.recordings);
  const songs = new Set(shown.songs);
  const items = results.filter((result) => {
    const repeated =
      (result.recording && recordings.has(result.recording.id)) ||
      (result.song && songs.has(result.song));
    if (repeated && !kept(result.id)) return false;
    if (result.recording) recordings.add(result.recording.id);
    if (result.song) songs.add(result.song);
    return true;
  });
  return { items, shown: { recordings, songs } };
}
