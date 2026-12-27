import type { ComponentChildren } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { api } from "./api";
import type { Ctx } from "./app";
import { Icon } from "./icons";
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
 * Plays the song on this phone, picture and sound, so a singer can check it is the right
 * version before queueing it. YouTube serves the two as separate files, so a silent <video>
 * runs beside an <audio> element whose own controls play, pause and scrub both.
 *
 * The picture is the slow one. Whenever it is not ready (at the start, after scrubbing, when
 * it runs out of data) the sound is held back until it is, so the two never drift apart and
 * the singer never listens to a black box.
 */
function Preview({ song }: { song: Song }) {
  const [state, setState] = useState<"idle" | "on" | "error">("idle");
  const [loading, setLoading] = useState(false);
  const [attempt, setAttempt] = useState(0);
  const video = useRef<HTMLVideoElement>(null);
  const audio = useRef<HTMLAudioElement>(null);
  /** True while this code, not the singer, has paused the sound to wait for the picture. */
  const held = useRef(false);
  /** True while this code, not the singer, is moving the sound's position. */
  const nudging = useRef(false);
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
    if (v.readyState >= 2 && Math.abs(a.currentTime - v.currentTime) > 0.25) {
      nudging.current = true;
      a.currentTime = v.currentTime;
    }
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
      if (!a || !v || a.paused || held.current || v.readyState < 3) return;
      if (v.paused) v.play().catch(() => {});
      // Moving the sound is instant; moving the picture would make it load again.
      if (Math.abs(v.currentTime - a.currentTime) > 0.35) {
        nudging.current = true;
        a.currentTime = v.currentTime;
      }
    }, 1000);
    return () => clearInterval(timer);
  }, [state]);

  const start = () => {
    setState("on");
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
            onWaiting={() => !audio.current?.paused && hold()}
            onError={fail}
            onClick={() => (audio.current?.paused ? audio.current?.play() : audio.current?.pause())}
          />
          {loading && <span class="preview-loading">画面加载中…</span>}
        </div>
        <audio
          ref={audio}
          class="preview-audio"
          controls
          preload="none"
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
            video.current?.play().catch(() => {});
          }}
          onPause={() => !held.current && video.current?.pause()}
          onSeeked={() => {
            if (nudging.current) {
              nudging.current = false;
              return;
            }
            const a = audio.current;
            const v = video.current;
            if (!a || !v) return;
            v.currentTime = a.currentTime;
            if (!a.paused) hold();
          }}
          onEnded={() => video.current?.pause()}
          onError={fail}
        />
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
