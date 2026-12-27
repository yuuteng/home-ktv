import { useEffect, useRef, useState } from "preact/hooks";
import { api } from "./api";
import { Header, type Ctx } from "./app";
import { Icon } from "./icons";
import { Bar, SongRow } from "./songs";
import type { QueueItem, Song } from "./types";
import { dropIndex, formatTime, shiftFor } from "./util";

/** Height of one queue row plus the gap under it; must match .q-row and .q-list in styles.css. */
const ROW = 62;

export function QueueTab({ ctx, onNickname }: { ctx: Ctx; onNickname: () => void }) {
  const { now, queue } = ctx.state;
  const [confirmClear, setConfirmClear] = useState(false);
  const [recent, setRecent] = useState<Song[]>([]);

  // A song joins the history when it starts, so look again whenever the current song changes.
  useEffect(() => {
    api.history().then((h) => setRecent(h.recent)).catch(() => {});
  }, [now?.item.id]);

  return (
    <div class="content">
      <Header ctx={ctx} onNickname={onNickname} title="已点" />

      {now ? (
        <section class="now-card glow" aria-label="正在播放">
          <span class="eyebrow">{now.phase === "PREPARING" ? "马上开始" : `正在唱 · ${now.item.by}`}</span>
          <span class="now-title">{now.item.song.title}</span>
          {now.phase === "PLAYING" && <Mirror videoId={now.item.song.videoId} positionMs={now.positionMs} paused={now.paused} poster={now.item.song.thumbnail} />}
          {now.phase === "PREPARING" ? (
            <div class="progress-line">
              <Bar percent={now.item.progress} />
              <span>正在准备 {now.item.progress}%</span>
            </div>
          ) : (
            <SeekLine positionMs={now.positionMs} durationMs={now.durationMs} onSeek={(ms) => ctx.run(() => api.seek(ms))} />
          )}
          <div class="now-actions">
            <button class="now-btn" disabled={now.phase !== "PLAYING"} onClick={() => ctx.run(api.restart)}>
              <Icon name="restart" size={20} />
              重唱
            </button>
            <button class="now-btn main" disabled={now.phase !== "PLAYING"} onClick={() => ctx.run(now.paused ? api.resume : api.pause)}>
              <Icon name={now.paused ? "play" : "pause"} size={20} filled={now.paused} />
              {now.paused ? "继续" : "暂停"}
            </button>
            <button class="now-btn" onClick={() => ctx.run(api.skip)}>
              <Icon name="skip" size={20} />
              切歌
            </button>
          </div>
        </section>
      ) : (
        <div class="empty">
          <p>现在没有歌在唱。</p>
          <button class="btn primary" onClick={() => ctx.goTab("pick")}>去点歌</button>
        </div>
      )}

      {queue.length > 0 && (
        <>
          <div class="section-row">
            <h2 class="section">接下来 · {queue.length} 首</h2>
            <div class="tools">
              <button class="text-btn" disabled={queue.length < 2} onClick={() => ctx.run(api.shuffle)}>
                <Icon name="shuffle" size={18} />
                打乱
              </button>
              {confirmClear ? (
                <button class="text-btn danger" onClick={() => { setConfirmClear(false); ctx.run(api.clear); }} onBlur={() => setConfirmClear(false)}>
                  确定清空？
                </button>
              ) : (
                <button class="text-btn" onClick={() => setConfirmClear(true)}>清空</button>
              )}
            </div>
          </div>
          <QueueList queue={queue} ctx={ctx} />
          {queue.length > 1 && <p class="hint center">按住左侧的点拖动，可以调整顺序</p>}
        </>
      )}
      {now && queue.length === 0 && <p class="hint center">后面没有歌了。</p>}

      {recent.length > 0 && (
        <>
          <h2 class="section">最近唱过</h2>
          <ul class="list">{recent.map((s) => <SongRow key={s.videoId} song={s} ctx={ctx} />)}</ul>
        </>
      )}
    </div>
  );
}

/**
 * What the TV is showing, silently, on the phone: the same file, read from the TV's disk and
 * kept in step with the TV's reported position. Handy for reading the lyrics from the sofa
 * corner, or for seeing where a scrub will land. Small differences are closed by playing a
 * touch faster or slower; only a large one (a scrub, a restart) makes the picture jump.
 */
function Mirror({ videoId, positionMs, paused, poster }: { videoId: string; positionMs: number; paused: boolean; poster: string }) {
  const video = useRef<HTMLVideoElement>(null);
  const [failed, setFailed] = useState(false);
  // The TV reports its position twice a second; between reports the clock is carried forward.
  const report = useRef({ positionMs, at: performance.now(), paused });
  report.current = { positionMs, at: performance.now(), paused };

  useEffect(() => setFailed(false), [videoId]);

  useEffect(() => {
    if (failed) return;
    const tick = () => {
      const v = video.current;
      if (!v || v.readyState < 1) return;
      const r = report.current;
      const target = (r.positionMs + (r.paused ? 0 : performance.now() - r.at)) / 1000;
      if (r.paused) {
        if (!v.paused) v.pause();
        if (Math.abs(v.currentTime - target) > 0.3 && !v.seeking) v.currentTime = target;
        return;
      }
      if (v.paused) v.play().catch(() => {});
      if (v.seeking) return;
      const ahead = v.currentTime - target;
      if (Math.abs(ahead) > 1.2) {
        v.playbackRate = 1;
        v.currentTime = target + 0.25;
      } else if (Math.abs(ahead) > 0.08) {
        v.playbackRate = ahead > 0 ? 0.9 : 1.1;
      } else {
        v.playbackRate = 1;
      }
    };
    const timer = setInterval(tick, 400);
    return () => clearInterval(timer);
  }, [failed, videoId]);

  if (failed) return null;
  return <video ref={video} class="mirror" muted playsInline autoPlay preload="auto" poster={poster} src={api.videoUrl(videoId)} onError={() => setFailed(true)} aria-label="电视上的画面" />;
}

/**
 * The song's progress, draggable: slide the dot and the TV jumps there on release. While a
 * finger is down the line follows the finger, not the TV, so it does not fight the drag.
 */
export function SeekLine({ positionMs, durationMs, onSeek }: { positionMs: number; durationMs: number; onSeek: (ms: number) => void }) {
  const [drag, setDrag] = useState<number | null>(null);
  // After release the TV needs a moment to report the new position; keep showing the target.
  const [sent, setSent] = useState<number | null>(null);
  useEffect(() => {
    if (sent === null) return;
    const timer = setTimeout(() => setSent(null), 1200);
    return () => clearTimeout(timer);
  }, [sent]);

  const ratioAt = (e: PointerEvent) => {
    const box = (e.currentTarget as HTMLElement).getBoundingClientRect();
    return Math.min(1, Math.max(0, (e.clientX - box.left) / box.width));
  };
  const shownMs = drag !== null ? drag * durationMs : (sent ?? positionMs);
  const ratio = durationMs > 0 ? Math.min(1, shownMs / durationMs) : 0;
  const usable = durationMs > 0;

  return (
    <div class="progress-line">
      <span>{formatTime(shownMs / 1000)}</span>
      <div
        class={drag !== null ? "seek dragging" : "seek"}
        role="slider"
        aria-label="播放进度"
        aria-valuemin={0}
        aria-valuemax={Math.round(durationMs / 1000)}
        aria-valuenow={Math.round(shownMs / 1000)}
        aria-valuetext={formatTime(shownMs / 1000)}
        tabIndex={0}
        onPointerDown={(e) => {
          if (!usable) return;
          (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
          setDrag(ratioAt(e));
        }}
        onPointerMove={(e) => drag !== null && setDrag(ratioAt(e))}
        onPointerUp={(e) => {
          if (drag === null) return;
          const target = ratioAt(e) * durationMs;
          setDrag(null);
          setSent(target);
          onSeek(target);
        }}
        onPointerCancel={() => setDrag(null)}
        onKeyDown={(e) => {
          if (!usable || (e.key !== "ArrowLeft" && e.key !== "ArrowRight")) return;
          const target = Math.min(durationMs, Math.max(0, positionMs + (e.key === "ArrowRight" ? 10_000 : -10_000)));
          setSent(target);
          onSeek(target);
        }}
      >
        <div class="seek-track">
          <div class="seek-fill" style={{ transform: `scaleX(${ratio})` }} />
        </div>
        <div class="seek-thumb" style={{ left: `${ratio * 100}%` }} />
      </div>
      <span>{formatTime(durationMs / 1000)}</span>
    </div>
  );
}

/** The waiting songs, reorderable by dragging the grip at the left of each row. */
function QueueList({ queue: fromTv, ctx }: { queue: QueueItem[]; ctx: Ctx }) {
  // After a drop the new order is shown at once, without waiting for the TV to confirm it.
  // Otherwise the row jumps back to where it was and then forward again a moment later.
  const [localOrder, setLocalOrder] = useState<string[] | null>(null);
  const [settling, setSettling] = useState(false);
  const tvOrder = fromTv.map((i) => i.id).join(",");
  const sameSongs = localOrder !== null && localOrder.length === fromTv.length && localOrder.every((id) => fromTv.some((i) => i.id === id));
  const queue = sameSongs ? localOrder!.map((id) => fromTv.find((i) => i.id === id)!) : fromTv;

  useEffect(() => {
    if (localOrder === null) return;
    // The TV has caught up, or the queue changed under us: its order is the truth again.
    if (!sameSongs || tvOrder === localOrder.join(",")) return setLocalOrder(null);
    // If the move never reached the TV, fall back to what the TV says.
    const timer = setTimeout(() => setLocalOrder(null), 3000);
    return () => clearTimeout(timer);
  }, [tvOrder, localOrder, sameSongs]);

  useEffect(() => {
    if (!settling) return;
    // Rows must not animate from their dragged offsets to the new layout: they are already there.
    const frame = requestAnimationFrame(() => requestAnimationFrame(() => setSettling(false)));
    return () => cancelAnimationFrame(frame);
  }, [settling]);

  const [drag, setDrag] = useState<{ id: string; from: number; offset: number } | null>(null);
  const startY = useRef(0);
  const target = drag ? dropIndex(drag.from, drag.offset, ROW, queue.length) : -1;

  const onDown = (e: PointerEvent, item: QueueItem, index: number) => {
    (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId);
    startY.current = e.clientY;
    setDrag({ id: item.id, from: index, offset: 0 });
  };
  const onMove = (e: PointerEvent) => {
    if (drag) setDrag({ ...drag, offset: e.clientY - startY.current });
  };
  const onUp = () => {
    if (!drag) return;
    if (target !== drag.from) {
      const ids = queue.map((i) => i.id);
      ids.splice(target, 0, ids.splice(drag.from, 1)[0]);
      setLocalOrder(ids);
      ctx.run(() => api.move(drag.id, target));
    }
    setSettling(true);
    setDrag(null);
  };

  return (
    <ol class={settling ? "q-list settling" : "q-list"}>
      {queue.map((item, index) => {
        const dragging = drag?.id === item.id;
        const y = drag ? (dragging ? drag.offset : shiftFor(index, drag.from, target, ROW)) : 0;
        return (
          <li key={item.id} class={dragging ? "q-row dragging" : "q-row"} style={{ transform: y ? `translateY(${y}px)` : undefined }}>
            <button
              class="grip"
              aria-label={`拖动调整《${item.song.title}》的顺序`}
              onPointerDown={(e) => onDown(e, item, index)}
              onPointerMove={onMove}
              onPointerUp={onUp}
              onPointerCancel={() => setDrag(null)}
            >
              <Icon name="grip" weight={3} />
            </button>
            <span class="q-index">{index + 1}</span>
            <span class="song-text">
              <span class="song-title">{item.song.title}</span>
              <span class="song-meta">
                <span class="ellipsis">
                  {item.by} 点的
                  {item.status === "PREPARING" && ` · 准备中 ${item.progress}%`}
                  {item.status === "READY" && " · 已就绪"}
                </span>
                {item.status === "FAILED" && <span class="failed">下载失败，轮到时重试</span>}
              </span>
            </span>
            <button class="icon-btn cyan-text" aria-label="顶歌，下一首播放" disabled={index === 0} onClick={() => ctx.run(() => api.top(item.id))}>
              <Icon name="top" size={18} />
            </button>
            <button class="icon-btn muted-text" aria-label="删除" onClick={() => ctx.run(() => api.remove(item.id))}>
              <Icon name="x" size={18} />
            </button>
          </li>
        );
      })}
    </ol>
  );
}
