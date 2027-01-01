import {
  useLayoutEffect,
  useRef,
  useState,
  useSyncExternalStore,
  type CSSProperties,
} from "react";
import { ChevronDown } from "lucide-react";
import { usePlayer } from "./PlaybackProvider";
import { coverPaint } from "../../../shared/ui/coverArt";
import { oklchToHex } from "../../../shared/ui/coverColor";
import {
  imageTone,
  roomColours,
  type CoverTone,
} from "../../../shared/ui/coverTone";
import NowPlayingAside from "./NowPlayingAside";
import { LyricsPanel } from "./NowPlayingLyrics";
import NowPlayingPhone, { type PhonePanel } from "./NowPlayingPhone";
import NowPlayingTablet from "./NowPlayingTablet";
import NowPlayingTrack from "./NowPlayingTrack";
import PlayerTrackActions from "./PlayerTrackActions";
import SleepTimerMenu from "./SleepTimerMenu";
import { useNowPlayingMotion } from "../hooks/useNowPlayingMotion";
import {
  PHONE_QUERY,
  TABLET_QUERY,
  useMediaQuery,
} from "../../../shared/hooks/useMediaQuery";
import type { Track } from "../model";

const DRAWN_CHROMA = 0.11;

function coverKey(current: Track | null) {
  return current?.release_id ?? current?.id ?? "none";
}

function roomTint(tone: CoverTone): CSSProperties {
  const room = roomColours(tone);
  const tint = (lightness: number, chroma: number) =>
    oklchToHex(lightness, Math.min(chroma, tone.chroma), tone.hue);
  return {
    "--np-room-dark": room.dark,
    "--np-room-light": room.light,
    "--np-tint": tint(0.82, 0.08),
    "--np-past": tint(0.66, 0.03),
    "--np-next": tint(0.8, 0.02),
  } as CSSProperties;
}

export default function NowPlaying({
  account,
  close,
  openQueue,
}: {
  account: string;
  close: () => void;
  openQueue: () => void;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  const phone = useMediaQuery(PHONE_QUERY);
  const tablet = useMediaQuery(TABLET_QUERY);
  const [panel, setPanel] = useState<PhonePanel>(null);
  const cover = useRef<HTMLDivElement>(null);
  const player = usePlayer();
  const current = useSyncExternalStore(
    player.subscribe,
    () => player.snapshot().current,
  );
  const [seen, setSeen] = useState<{ cover: string; tone: CoverTone }>();
  const shown = coverKey(current);
  const tone =
    seen?.cover === shown
      ? seen.tone
      : { hue: coverPaint("album", shown).hue, chroma: DRAWN_CHROMA };
  const readCover = (image: HTMLImageElement) => {
    const read = imageTone(image);
    if (read) setSeen({ cover: shown, tone: read });
  };
  useLayoutEffect(() => {
    const element = dialog.current;
    element?.showModal();
    return () => element?.close();
  }, []);
  const motion = useNowPlayingMotion(dialog, cover, () =>
    dialog.current?.close(),
  );
  return (
    <dialog
      ref={dialog}
      className="now-playing-dialog"
      aria-label="Now playing"
      style={roomTint(tone)}
      onClose={close}
      onCancel={(event) => {
        event.preventDefault();
        motion.requestClose();
      }}
    >
      <div className="np-room" data-np-fade="" aria-hidden="true" />
      {!(phone && panel) && (
        <header data-np-fade="">
          <button
            className="icon-button"
            aria-label="Close now playing"
            onClick={motion.requestClose}
          >
            <ChevronDown size={22} />
          </button>
          <span>Now playing</span>
          {current ? (
            <span className="np-header-actions">
              <SleepTimerMenu />
              <PlayerTrackActions
                track={current}
                liking={false}
                onNavigate={close}
              />
            </span>
          ) : (
            <span aria-hidden="true" className="np-header-balance" />
          )}
        </header>
      )}
      <div
        className="np-body"
        data-panel={phone ? (panel ?? "player") : undefined}
      >
        {phone ? (
          <NowPlayingPhone
            account={account}
            current={current}
            panel={panel}
            choose={setPanel}
            leave={close}
            openQueue={openQueue}
            track={
              <NowPlayingTrack
                account={account}
                current={current}
                cover={cover}
                readCover={readCover}
                close={close}
              />
            }
          />
        ) : tablet ? (
          <NowPlayingTablet
            account={account}
            current={current}
            panel={panel === "source" ? "source" : "lyrics"}
            choose={(next) => setPanel(next ?? "lyrics")}
            leave={close}
            openQueue={openQueue}
            track={
              <NowPlayingTrack
                account={account}
                current={current}
                cover={cover}
                readCover={readCover}
                close={close}
              />
            }
          />
        ) : (
          <>
            <NowPlayingTrack
              account={account}
              current={current}
              cover={cover}
              readCover={readCover}
              close={close}
            />
            <LyricsPanel account={account} track={current} leave={close} />
            <NowPlayingAside
              account={account}
              track={current}
              openQueue={openQueue}
              leave={close}
            />
          </>
        )}
      </div>
    </dialog>
  );
}
