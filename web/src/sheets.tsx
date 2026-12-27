import type { ComponentChildren } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { api } from "./api";
import type { Ctx } from "./app";
import { Icon } from "./icons";
import { SeekLine } from "./queue";
import { Badge, Thumb } from "./songs";
import type { Song } from "./types";
import { formatTime, randomNickname } from "./util";

/** A panel that slides up from the bottom. Tapping the dimmed area or pressing Escape closes it. */
function Sheet({ label, onClose, children }: { label: string; onClose: () => void; children: ComponentChildren }) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && onClose();
    addEventListener("keydown", onKey);
    return () => removeEventListener("keydown", onKey);
  }, [onClose]);

  return (
    <div class="scrim" onClick={onClose}>
      <div class="sheet glow" role="dialog" aria-modal="true" aria-label={label} onClick={(e) => e.stopPropagation()}>
        {children}
      </div>
    </div>
  );
}

export function NicknameSheet({ current, onSave, onClose }: { current: string; onSave: (name: string) => void; onClose: () => void }) {
  const [name, setName] = useState(current);
  return (
    <Sheet label="修改昵称" onClose={onClose}>
      <h2 class="sheet-title">你的昵称</h2>
      <p class="sheet-text">电视上会显示是谁点的歌。已经帮你起了一个，不改也能直接点歌。</p>
      <form
        class="sheet-form"
        onSubmit={(e) => {
          e.preventDefault();
          onSave(name);
        }}
      >
        <div class="nick-row">
          <input class="nick-input" type="text" maxLength={12} aria-label="昵称" value={name} onInput={(e) => setName((e.currentTarget as HTMLInputElement).value)} />
          <button type="button" class="btn outline tall" onClick={() => setName(randomNickname())}>
            <Icon name="shuffle" size={18} />
            随机
          </button>
        </div>
        <button type="submit" class="btn primary block">保存</button>
      </form>
      <p class="hint center">昵称只存在这台手机上，不需要注册</p>
    </Sheet>
  );
}

/**
 * True on iPhones, iPads and Safari, whose own player handles YouTube's HLS stream (MPEG-TS
 * picture, packed AAC sound). Chrome also claims HLS support but cannot parse this stream.
 */
const nativeHls =
  typeof document !== "undefined" &&
  navigator.vendor.startsWith("Apple") &&
  document.createElement("video").canPlayType("application/vnd.apple.mpegurl") !== "";

/**
 * Plays the song on this phone, picture and sound, so a singer can check it is the right
 * version before queueing it.
 *
 * On Apple devices YouTube's HLS stream goes into one ordinary <video>: the system player then
 * gets the length and the scrubbing right. Elsewhere, and for the rare song without an HLS
 * stream, two separate files are played in step instead.
 */
function Preview({ song }: { song: Song }) {
  const [state, setState] = useState<"idle" | "on" | "failed">("idle");
  const video = useRef<HTMLVideoElement>(null);

  // Looking the song up takes the TV a second or two; start that as soon as the sheet opens.
  useEffect(() => {
    if (nativeHls) fetch(api.previewHlsUrl(song.videoId)).catch(() => {});
  }, [song.videoId]);

  if (!nativeHls || state === "failed") return <TwoFilePreview song={song} />;
  return (
    <>
      {state === "idle" && (
        <button
          class="btn outline block"
          onClick={() => {
            setState("on");
            // play() must happen inside this tap, or phones refuse to play with sound.
            video.current?.play().catch(() => {});
          }}
        >
          <Icon name="play" size={18} filled />
          试看
        </button>
      )}
      <div class="preview" hidden={state === "idle"}>
        <video
          ref={video}
          class="preview-video"
          controls
          playsInline
          preload="none"
          poster={song.thumbnail}
          src={api.previewHlsUrl(song.videoId)}
          onError={() => state === "on" && setState("failed")}
        />
      </div>
    </>
  );
}

/**
 * The preview for browsers without HLS. YouTube serves picture and sound as separate files, so
 * a silent <video> runs beside a hidden <audio> element, and this component draws the play
 * button and the progress line itself. The browser's own audio controls are not used: on these
 * split files they show a wrong length and stutter while a finger drags.
 *
 * The picture is the slow one, so at the start and after scrubbing the sound is held back
 * until the picture is ready. Once the sound is running it is never touched again: any
 * interruption of sound is heard at once, while the picture can catch up unnoticed by playing
 * a few percent faster or slower.
 */
function TwoFilePreview({ song }: { song: Song }) {
  const [state, setState] = useState<"idle" | "on" | "error">("idle");
  const [loading, setLoading] = useState(false);
  const [positionMs, setPositionMs] = useState(0);
  /** What the singer asked for; the sound itself may be held back for the picture meanwhile. */
  const [playing, setPlaying] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const video = useRef<HTMLVideoElement>(null);
  const audio = useRef<HTMLAudioElement>(null);
  /** True while this code, not the singer, has paused the sound to wait for the picture. */
  const held = useRef(false);
  /** True from the opening tap until its own "play" event has passed; that one is not the singer's. */
  const opening = useRef(false);
  const giveUp = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);

  // Looking the song up takes the TV a second or two; start that as soon as the sheet opens.
  useEffect(() => {
    fetch(api.previewUrl(song.videoId, "video"), { headers: { Range: "bytes=0-0" } }).catch(() => {});
    return () => clearTimeout(giveUp.current);
  }, [song.videoId]);

  const release = () => {
    const a = audio.current;
    const v = video.current;
    if (!a || !v || !held.current) return;
    held.current = false;
    clearTimeout(giveUp.current);
    setLoading(false);
    v.play().catch(() => {});
    a.play().catch(() => {});
  };

  const hold = () => {
    const a = audio.current;
    if (!a || held.current) return;
    held.current = true;
    a.pause();
    setLoading(true);
    // A picture that never arrives must not keep the sound silent for good.
    clearTimeout(giveUp.current);
    giveUp.current = setTimeout(release, 6_000);
  };

  const pictureReady = () => {
    const v = video.current;
    if (v && v.readyState >= 3 && !v.seeking) release();
  };

  useEffect(() => {
    if (state !== "on") return;
    const timer = setInterval(() => {
      const a = audio.current;
      const v = video.current;
      if (!a || !v || a.paused || held.current || v.readyState < 2 || v.seeking) return;
      if (v.paused) v.play().catch(() => {});
      const ahead = v.currentTime - a.currentTime;
      if (Math.abs(ahead) > 1.5) {
        // Too far apart to close by speed alone: jump the picture a little past the sound.
        v.playbackRate = 1;
        v.currentTime = a.currentTime + 0.2;
      } else if (Math.abs(ahead) > 0.08) {
        // Gentle when nearly there, firmer when clearly off; neither is visible on lyrics.
        const step = Math.abs(ahead) > 0.3 ? 0.12 : 0.06;
        v.playbackRate = ahead > 0 ? 1 - step : 1 + step;
      } else {
        v.playbackRate = 1;
      }
    }, 500);
    return () => clearInterval(timer);
  }, [state]);

  const toggle = () => {
    const a = audio.current;
    if (!a) return;
    if (held.current) {
      // Pausing while the picture is still loading: stop waiting for it.
      held.current = false;
      clearTimeout(giveUp.current);
      setLoading(false);
      video.current?.pause();
      setPlaying(false);
    } else if (a.paused) {
      a.play().catch(() => {});
    } else {
      a.pause();
    }
  };

  const start = () => {
    setState("on");
    setPlaying(true);
    // Both play() calls must happen inside this tap, or phones refuse to play sound later.
    opening.current = true;
    setTimeout(() => (opening.current = false), 800);
    video.current?.play().catch(() => {});
    audio.current?.play().catch(() => {});
    hold();
  };

  // A first request now and then fails while the TV is still looking the song up.
  const fail = () => {
    if (state !== "on") return;
    if (attempt < 2) setTimeout(() => setAttempt((n) => n + 1), 2500);
    else setState("error");
  };

  return (
    <>
      {state === "idle" && (
        <button class="btn outline block" onClick={start}>
          <Icon name="play" size={18} filled />
          试看
        </button>
      )}
      <div class="preview" hidden={state === "idle"}>
        <div class="preview-frame">
          <video
            ref={video}
            class="preview-video"
            muted
            playsInline
            preload="none"
            poster={song.thumbnail}
            src={api.previewUrl(song.videoId, "video", attempt)}
            onCanPlay={pictureReady}
            onPlaying={pictureReady}
            onSeeked={pictureReady}
            onError={fail}
            onClick={() => (audio.current?.paused ? audio.current?.play() : audio.current?.pause())}
          />
          {loading && <span class="preview-loading">画面加载中…</span>}
        </div>
        <audio
          ref={audio}
          preload="none"
          onTimeUpdate={() => setPositionMs((audio.current?.currentTime ?? 0) * 1000)}
          src={api.previewUrl(song.videoId, "audio", attempt)}
          onPlay={() => {
            if (opening.current) {
              // The opening tap's own play: the sound stays held until the picture is ready.
              opening.current = false;
              if (held.current) audio.current?.pause();
              return;
            }
            // The singer pressed play while the sound was held: their wish wins.
            if (held.current) {
              held.current = false;
              clearTimeout(giveUp.current);
              setLoading(false);
            }
            setPlaying(true);
            video.current?.play().catch(() => {});
          }}
          onPause={() => {
            if (held.current) return;
            setPlaying(false);
            video.current?.pause();
          }}
          onSeeked={() => {
            const a = audio.current;
            const v = video.current;
            if (!a || !v) return;
            v.currentTime = a.currentTime;
            if (!a.paused) hold();
          }}
          onEnded={() => video.current?.pause()}
          onError={fail}
        />
        <div class="preview-bar">
          <button class="preview-play" aria-label={playing ? "暂停" : "播放"} onClick={toggle}>
            <Icon name={playing ? "pause" : "play"} size={20} filled={!playing} />
          </button>
          <SeekLine
            positionMs={positionMs}
            durationMs={song.durationSec > 0 ? song.durationSec * 1000 : (audio.current?.duration || 0) * 1000}
            onSeek={(ms) => {
              const a = audio.current;
              if (!a) return;
              a.currentTime = ms / 1000;
              setPositionMs(ms);
            }}
          />
        </div>
        {state === "error" && <p class="hint">这首歌暂时不能试看，可以直接点歌。</p>}
      </div>
    </>
  );
}

/** More actions for one song: queue it, queue it next, or keep it in favourites. */
export function SongSheet({ song, ctx, onClose }: { song: Song; ctx: Ctx; onClose: () => void }) {
  const favorite = ctx.favorites.some((s) => s.videoId === song.videoId);
  const queued = ctx.queued.has(song.videoId);
  const add = (next: boolean) => {
    ctx.addSong(song, next);
    onClose();
  };
  return (
    <Sheet label={song.title} onClose={onClose}>
      <div class="sheet-song">
        <Thumb song={song} />
        <div class="song-text">
          <span class="sheet-song-title">{song.title}</span>
          <span class="song-meta">
            <Badge tag={song.tag} />
            <span class="ellipsis">
              {song.channel}
              {song.durationSec > 0 && ` · ${formatTime(song.durationSec)}`}
            </span>
          </span>
        </div>
      </div>
      <Preview song={song} />
      {queued && <p class="hint">这首已经在队列里了，可以再点一次。</p>}
      <div class="sheet-actions">
        <button class="btn primary block" onClick={() => add(false)}>点歌</button>
        <button class="btn outline block" onClick={() => add(true)}>
          <Icon name="top" size={18} />
          顶歌
        </button>
        <button class="btn outline block" onClick={() => ctx.toggleFav(song)}>
          <Icon name="star" size={18} filled={favorite} />
          {favorite ? "取消收藏" : "收藏"}
        </button>
      </div>
    </Sheet>
  );
}
