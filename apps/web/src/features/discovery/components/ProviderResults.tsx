import type { Schema } from "../../../shared/schema";
import { useLayoutEffect, useRef } from "react";
import { Link, router } from "@inertiajs/react";
import { LoaderCircle, Pause, Play } from "lucide-react";

import type { ProviderSelection, SelectionIntent } from "../hooks/useDiscovery";
import ActionMenu from "../../../shared/ui/ActionMenu";
import { time } from "../../../shared/format";
import Artwork from "../../artwork/components/Artwork";
import ProviderCover from "./ProviderCover";
import type { ResultCover } from "../api/resultCovers";
import { usePlayer } from "../../playback/components/PlaybackProvider";
import {
  PlayingBars,
  PlayingStatus,
} from "../../playback/components/PlayingBars";
import {
  rowPlayState,
  useNowPlaying,
  type RowPlayState,
} from "../../playback/hooks/useNowPlaying";

const knownArtist = (artist: string | null | undefined) =>
  artist && artist.trim().toLowerCase() !== "unknown artist" ? artist : "";

type ResultProps = {
  hit: Schema<"ServiceSearchResult">;
  saved?: Schema<"Recording">;
  selections: readonly ProviderSelection[];
  disabled: boolean;
  canPlay: boolean;
  service: string;
  cover?: ResultCover;
  playState: RowPlayState;
  onToggle: () => void;
  onSelect: (
    hit: Schema<"ServiceSearchResult">,
    intent: SelectionIntent,
  ) => void;
};
function ProviderResult({
  hit,
  saved,
  selections,
  disabled,
  canPlay,
  service,
  cover,
  playState,
  onToggle,
  onSelect,
}: ResultProps) {
  const play = useRef<HTMLButtonElement>(null);
  const save = useRef<HTMLButtonElement>(null);
  const savedLink = useRef<HTMLAnchorElement>(null);
  const restore = useRef<SelectionIntent | null>(null);
  const own = selections.filter((selection) => selection.id === hit.id);
  const pendingFor = (intent: SelectionIntent) =>
    own.some((selection) => selection.pending && selection.intent === intent);
  const playing = pendingFor("play");
  const saving = pendingFor("save");
  const current = own.at(-1) ?? null;
  useLayoutEffect(() => {
    if (!restore.current || disabled) return;
    if (restore.current === "play" ? playing : saving) return;
    const intent = restore.current;
    restore.current = null;
    if (
      [document.body, play.current, save.current].includes(
        document.activeElement as HTMLElement,
      )
    ) {
      (intent === "play"
        ? play.current
        : saved
          ? savedLink.current
          : save.current
      )?.focus();
    }
  }, [disabled, playing, saving, saved]);
  function select(intent: SelectionIntent) {
    const button = intent === "play" ? play.current : save.current;
    if (document.activeElement === button) restore.current = intent;
    onSelect(hit, intent);
  }
  const playOrPause = () => (playState ? onToggle() : select("play"));
  const duration =
    hit.duration_ms == null ? null : time(hit.duration_ms / 1000);
  const fallback = {
    id: hit.release?.id ?? hit.id,
    title: hit.release?.title ?? hit.title,
    artist: hit.artist,
  };
  const where = saved ? "in your library" : "not in your library";
  return (
    <li
      className={playState ? "provider-result playing-row" : "provider-result"}
      aria-current={playState ? "true" : undefined}
      tabIndex={-1}
      data-search-row=""
      onKeyDown={(event) => {
        if (
          event.target !== event.currentTarget ||
          event.key !== "Enter" ||
          disabled ||
          !canPlay
        )
          return;
        event.preventDefault();
        if (event.metaKey || event.ctrlKey) select("queue");
        else playOrPause();
      }}
    >
      <span className="provider-result-cover">
        {cover && !saved ? (
          <ProviderCover url={cover(hit.id)} fallback={fallback} />
        ) : (
          <Artwork size="small" recording={saved?.id} fallback={fallback} />
        )}
        {playState && <PlayingBars state={playState} />}
      </span>
      {playState && <PlayingStatus state={playState} />}
      <div className="provider-result-copy">
        <h3>{hit.title}</h3>
        <p>
          {[
            knownArtist(hit.artist) || knownArtist(saved?.artist),
            service,
            where,
          ]
            .filter(Boolean)
            .join(" · ")}
        </p>
        {current?.pending && (
          <small role="status">
            {current.intent === "play"
              ? "Preparing playback…"
              : current.intent === "save"
                ? "Adding to your library…"
                : "Adding to your queue…"}
          </small>
        )}
      </div>
      <span
        className="provider-duration"
        aria-label={duration ? `Duration ${duration}` : undefined}
        aria-hidden={duration ? undefined : true}
      >
        {duration}
      </span>
      <button
        className="icon-button provider-play"
        data-unplayable={canPlay ? undefined : ""}
        ref={play}
        aria-label={`${playState === "playing" ? "Pause" : "Play"} ${hit.title}`}
        aria-busy={playing || undefined}
        disabled={disabled || playing || !canPlay}
        onClick={playOrPause}
      >
        {playing ? (
          <LoaderCircle className="provider-busy" size={16} />
        ) : playState === "playing" ? (
          <Pause size={14} fill="currentColor" />
        ) : (
          <Play size={14} fill="currentColor" />
        )}
      </button>
      <div className="provider-result-action">
        {saved ? (
          <Link
            className="text-link"
            ref={savedLink}
            href={`/recordings/${encodeURIComponent(saved.id)}`}
            aria-label={`View ${hit.title} in library`}
          >
            Open
          </Link>
        ) : (
          <button
            type="button"
            className="text-link"
            ref={save}
            aria-label={`Add ${hit.title} to library`}
            aria-busy={saving || undefined}
            disabled={disabled || saving}
            onClick={() => select("save")}
          >
            {saving ? "Adding…" : "Add to library"}
          </button>
        )}
      </div>
      <ActionMenu
        label={`Actions for ${hit.title}`}
        triggerClassName="icon-button provider-menu"
        align="end"
        items={[
          saved
            ? {
                label: "Open in library",
                onSelect: () =>
                  router.visit(`/recordings/${encodeURIComponent(saved.id)}`),
              }
            : {
                label: "Add to library",
                disabled: disabled || saving,
                onSelect: () => select("save"),
              },
          {
            label: "Play next",
            disabled: disabled || !canPlay || pendingFor("play_next"),
            onSelect: () => select("play_next"),
          },
          {
            label: "Add to queue",
            disabled: disabled || !canPlay || pendingFor("queue"),
            onSelect: () => select("queue"),
          },
        ]}
      />
      {current?.error && (
        <p className="provider-result-error" role="alert">
          {current.error}{" "}
          <Link
            className="text-link"
            href="/discover"
            only={["connections", "service_names"]}
            preserveState
            preserveScroll
            replace
          >
            Refresh services
          </Link>
        </p>
      )}
    </li>
  );
}
export default function ProviderResults({
  items,
  saved,
  selections,
  pending,
  canPlay,
  service,
  cover,
  onSelect,
}: {
  items: Schema<"ServiceSearchResult">[];
  saved: ReadonlyMap<string, Schema<"Recording">>;
  selections: readonly ProviderSelection[];
  pending: boolean;
  canPlay: boolean;
  service: string;
  cover?: ResultCover;
  onSelect: ResultProps["onSelect"];
}) {
  const player = usePlayer();
  const nowPlaying = useNowPlaying();
  return (
    <ol
      className="provider-results"
      aria-label="Music search results"
      aria-busy={pending}
    >
      {items.map((hit) => (
        <ProviderResult
          key={hit.id}
          hit={hit}
          saved={saved.get(hit.id)}
          selections={selections}
          disabled={pending}
          canPlay={canPlay}
          service={service}
          cover={cover}
          playState={rowPlayState(nowPlaying, saved.get(hit.id) ?? null)}
          onToggle={() => void player.toggle()}
          onSelect={onSelect}
        />
      ))}
    </ol>
  );
}
