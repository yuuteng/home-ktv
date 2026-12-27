import { useEffect, useRef, useState } from "preact/hooks";
import { api } from "./api";
import { Header, type Ctx } from "./app";
import { Icon } from "./icons";
import { Bar } from "./songs";
import type { CacheInfo } from "./types";
import { formatSize, pitchLabel } from "./util";

const MIN_PITCH = -6;
const MAX_PITCH = 6;

/**
 * A value the singer steps with buttons. It shows the singer's own latest choice until the TV
 * reports the same value, or for a moment at most, and then follows the TV again.
 *
 * Requests go out one at a time and only the newest value is sent next. Two requests in the
 * air at once can reach the TV in either order, which would leave it on the older value.
 */
function useStepped(fromTv: number, send: (value: number) => Promise<unknown>, onError: (e: Error) => void): [number, (value: number) => void] {
  const [mine, setMine] = useState<number | null>(null);
  const busy = useRef(false);
  const waiting = useRef<number | null>(null);

  useEffect(() => {
    if (mine === null) return;
    if (mine === fromTv && !busy.current) return setMine(null);
    const timer = setTimeout(() => setMine(null), 1500);
    return () => clearTimeout(timer);
  }, [mine, fromTv]);

  const flush = (value: number) => {
    busy.current = true;
    send(value)
      .catch(onError)
      .finally(() => {
        busy.current = false;
        const next = waiting.current;
        waiting.current = null;
        if (next !== null && next !== value) flush(next);
      });
  };

  return [
    mine ?? fromTv,
    (value) => {
      setMine(value);
      if (busy.current) waiting.current = value;
      else flush(value);
    },
  ];
}

export function RemoteTab({ ctx, onNickname }: { ctx: Ctx; onNickname: () => void }) {
  const { now } = ctx.state;
  const fail = (e: Error) => ctx.toast(e.message || "操作失败", "error");
  // Taps count from what the singer sees, not from what the TV last confirmed: two quick taps
  // on "+" must give +2 even though the TV has not answered the first one yet.
  const [pitch, setPitch] = useStepped(ctx.state.pitch, (v) => api.pitch(v, now?.item.id), fail);
  const [volume, setVolume] = useStepped(ctx.state.volume, api.volume, fail);
  const playing = now?.phase === "PLAYING";
  const [cache, setCache] = useState<CacheInfo | null>(null);
  const [confirming, setConfirming] = useState(false);

  // Downloads finish in the background all the time, so the figure is re-read while this tab is open.
  useEffect(() => {
    const read = () => api.cache().then(setCache).catch(() => {});
    read();
    const timer = setInterval(read, 5000);
    return () => clearInterval(timer);
  }, []);

  const clear = () => {
    setConfirming(false);
    api
      .clearCache()
      .then((left) => {
        setCache(left);
        ctx.toast("已清理电视上下载的歌曲");
      })
      .catch((e: Error) => ctx.toast(e.message || "清理失败", "error"));
  };

  return (
    <div class="content">
      <Header ctx={ctx} onNickname={onNickname} title="遥控" />

      <div class="remote-now">
        <span class="eyebrow">{now ? (playing ? `正在唱 · ${now.item.by}` : `正在准备 ${now.item.progress}%`) : "现在没有歌在唱"}</span>
        <span class="now-title">{now ? now.item.song.title : "点一首歌再来"}</span>
      </div>

      <div class="big-row">
        <button class="big" disabled={!playing} onClick={() => ctx.run(api.restart)}>
          <Icon name="restart" size={28} />
          重唱
        </button>
        <button class="big main" disabled={!playing} onClick={() => ctx.run(now?.paused ? api.resume : api.pause)}>
          <Icon name={now?.paused ? "play" : "pause"} size={28} filled={!!now?.paused} />
          {now?.paused ? "继续" : "暂停"}
        </button>
        <button class="big" disabled={!now} onClick={() => ctx.run(api.skip)}>
          <Icon name="skip" size={28} />
          切歌
        </button>
      </div>

      <h2 class="section">升降调</h2>
      <div class="stepper">
        <button class="step" aria-label="降调" disabled={!playing || pitch <= MIN_PITCH} onClick={() => setPitch(pitch - 1)}>
          <Icon name="minus" size={24} />
        </button>
        <div class="step-value">
          <span class="step-number">{pitch > 0 ? `+${pitch}` : pitch}</span>
          <span class="step-label">{pitchLabel(pitch)}</span>
        </div>
        <button class="step" aria-label="升调" disabled={!playing || pitch >= MAX_PITCH} onClick={() => setPitch(pitch + 1)}>
          <Icon name="plus" size={24} />
        </button>
      </div>
      <button class="text-btn center" disabled={pitch === 0} onClick={() => setPitch(0)}>
        恢复原调
      </button>
      <p class="hint center">换歌时自动回到原调</p>

      <h2 class="section">电视音量</h2>
      <div class="stepper">
        <button class="step" aria-label="音量减" disabled={volume <= 0} onClick={() => setVolume(volume - 10)}>
          <Icon name="minus" size={24} />
        </button>
        <div class="volume">
          <Icon name="vol" />
          <Bar percent={volume} cyan thick />
          <span class="volume-number">{volume}</span>
        </div>
        <button class="step" aria-label="音量加" disabled={volume >= 100} onClick={() => setVolume(volume + 10)}>
          <Icon name="plus" size={24} />
        </button>
      </div>

      <h2 class="section">设置</h2>
      <div class="setting">
        <div class="setting-text">
          <span class="setting-title">电视上下载的歌曲</span>
          <span class="hint">{cache ? `${cache.songs} 首，占用 ${formatSize(cache.bytes)}。满 4 GB 会自动删最久没唱的。` : "读取中…"}</span>
        </div>
        {confirming ? (
          <div class="setting-confirm">
            <button class="btn primary" onClick={clear}>确认清理</button>
            <button class="btn outline" onClick={() => setConfirming(false)}>取消</button>
          </div>
        ) : (
          <button class="btn outline" disabled={!cache || cache.songs === 0} onClick={() => setConfirming(true)}>清理缓存</button>
        )}
      </div>
      <p class="hint">正在唱的和排队中的歌不会被删。清理后再点同一首歌需要重新下载。</p>
    </div>
  );
}
