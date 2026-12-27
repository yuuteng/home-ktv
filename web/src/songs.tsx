import { api } from "./api";
import type { Ctx } from "./app";
import { Icon } from "./icons";
import type { Song } from "./types";
import { formatTime } from "./util";

/** A progress track. The fill is scaled rather than resized so that it animates without relayout. */
export function Bar({ percent, cyan = false, thick = false }: { percent: number; cyan?: boolean; thick?: boolean }) {
  const ratio = Math.min(1, Math.max(0, percent / 100));
  return (
    <div class={thick ? "bar thick" : "bar"}>
      <div class={cyan ? "bar-fill cyan" : "bar-fill"} style={{ transform: `scaleX(${ratio})` }} />
    </div>
  );
}

export function Badge({ tag }: { tag: string }) {
  if (!tag) return null;
  const kind = tag === "伴奏" ? "backing" : tag === "原唱" ? "original" : "ktv";
  return <span class={`badge ${kind}`}>{tag}</span>;
}

export function Thumb({ song }: { song: Song }) {
  return (
    <span class="thumb">
      <Icon name="note" size={24} />
      {/* The placeholder icon stays underneath, so a thumbnail that fails to load leaves no hole. */}
      {song.thumbnail && <img src={song.thumbnail} alt="" loading="lazy" referrerpolicy="no-referrer" onError={(e) => ((e.currentTarget as HTMLImageElement).style.display = "none")} />}
    </span>
  );
}

/** One song with its "顶歌" and "点歌" buttons. Tapping the picture or title opens more actions. */
export function SongRow({ song, ctx }: { song: Song; ctx: Ctx }) {
  const queued = ctx.queued.has(song.videoId);
  return (
    <li class="song-row">
      <button class="song-main" onClick={() => ctx.openSong(song)} aria-label={`${song.title}，更多操作`}>
        <Thumb song={song} />
        <span class="song-text">
          <span class="song-title">{song.title}</span>
          <span class="song-meta">
            <Badge tag={song.tag} />
            <span class="ellipsis">
              {song.channel}
              {song.durationSec > 0 && ` · ${formatTime(song.durationSec)}`}
            </span>
          </span>
        </span>
      </button>
      {queued ? (
        <span class="queued-mark">已点</span>
      ) : (
        <>
          <button class="icon-btn outline" aria-label="顶歌，下一首播放" onClick={() => ctx.addSong(song, true)}>
            <Icon name="top" />
          </button>
          <button class="btn primary" onClick={() => ctx.addSong(song, false)}>
            点歌
          </button>
        </>
      )}
    </li>
  );
}

/** The slim "正在唱" strip shown above the tab bar while browsing songs. */
export function NowBar({ ctx }: { ctx: Ctx }) {
  const now = ctx.state.now;
  if (!now) return null;
  const preparing = now.phase === "PREPARING";
  const percent = preparing ? now.item.progress : now.durationMs > 0 ? (now.positionMs / now.durationMs) * 100 : 0;
  return (
    <section class="nowbar glow" aria-label="正在播放">
      <div class="nowbar-row">
        <button class="nowbar-text" onClick={() => ctx.goTab("queue")}>
          <span class="eyebrow">{preparing ? `正在准备 ${now.item.progress}%` : `正在唱 · ${now.item.by}`}</span>
          <span class="nowbar-title">{now.item.song.title}</span>
        </button>
        <button class="icon-btn round" aria-label="重唱" disabled={preparing} onClick={() => ctx.run(api.restart)}>
          <Icon name="restart" />
        </button>
        <button class="icon-btn round cyan" aria-label={now.paused ? "继续" : "暂停"} disabled={preparing} onClick={() => ctx.run(now.paused ? api.resume : api.pause)}>
          <Icon name={now.paused ? "play" : "pause"} filled={now.paused} />
        </button>
        <button class="icon-btn round" aria-label="切歌" onClick={() => ctx.run(api.skip)}>
          <Icon name="skip" />
        </button>
      </div>
      <Bar percent={percent} />
    </section>
  );
}
