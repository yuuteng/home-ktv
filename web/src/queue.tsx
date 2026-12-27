import { useRef, useState } from "preact/hooks";
import { api } from "./api";
import { Header, type Ctx } from "./app";
import { Icon } from "./icons";
import { Bar } from "./songs";
import type { QueueItem } from "./types";
import { dropIndex, formatTime, shiftFor } from "./util";

/** Height of one queue row plus the gap under it; must match .q-row and .q-list in styles.css. */
const ROW = 62;

export function QueueTab({ ctx, onNickname }: { ctx: Ctx; onNickname: () => void }) {
  const { now, queue } = ctx.state;
  const [confirmClear, setConfirmClear] = useState(false);

  return (
    <div class="content">
      <Header ctx={ctx} onNickname={onNickname} title="已点" />

      {now ? (
        <section class="now-card glow" aria-label="正在播放">
          <span class="eyebrow">{now.phase === "PREPARING" ? "马上开始" : `正在唱 · ${now.item.by}`}</span>
          <span class="now-title">{now.item.song.title}</span>
          {now.phase === "PREPARING" ? (
            <div class="progress-line">
              <Bar percent={now.item.progress} />
              <span>正在准备 {now.item.progress}%</span>
            </div>
          ) : (
            <div class="progress-line">
              <span>{formatTime(now.positionMs / 1000)}</span>
              <Bar percent={now.durationMs > 0 ? (now.positionMs / now.durationMs) * 100 : 0} />
              <span>{formatTime(now.durationMs / 1000)}</span>
            </div>
          )}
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
    </div>
  );
}

/** The waiting songs, reorderable by dragging the grip at the left of each row. */
function QueueList({ queue, ctx }: { queue: QueueItem[]; ctx: Ctx }) {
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
    if (target !== drag.from) ctx.run(() => api.move(drag.id, target));
    setDrag(null);
  };

  return (
    <ol class="q-list">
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
