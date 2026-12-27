import { api } from "./api";
import { Header, type Ctx } from "./app";
import { Icon } from "./icons";
import { Bar } from "./songs";
import { pitchLabel } from "./util";

const MIN_PITCH = -6;
const MAX_PITCH = 6;

export function RemoteTab({ ctx, onNickname }: { ctx: Ctx; onNickname: () => void }) {
  const { now, pitch, volume } = ctx.state;
  const playing = now?.phase === "PLAYING";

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
        <button class="step" aria-label="降调" disabled={!playing || pitch <= MIN_PITCH} onClick={() => ctx.run(() => api.pitch(pitch - 1))}>
          <Icon name="minus" size={24} />
        </button>
        <div class="step-value">
          <span class="step-number">{pitch > 0 ? `+${pitch}` : pitch}</span>
          <span class="step-label">{pitchLabel(pitch)}</span>
        </div>
        <button class="step" aria-label="升调" disabled={!playing || pitch >= MAX_PITCH} onClick={() => ctx.run(() => api.pitch(pitch + 1))}>
          <Icon name="plus" size={24} />
        </button>
      </div>
      <button class="text-btn center" disabled={pitch === 0} onClick={() => ctx.run(() => api.pitch(0))}>
        恢复原调
      </button>
      <p class="hint center">换歌时自动回到原调</p>

      <h2 class="section">电视音量</h2>
      <div class="stepper">
        <button class="step" aria-label="音量减" disabled={volume <= 0} onClick={() => ctx.run(() => api.volume(volume - 10))}>
          <Icon name="minus" size={24} />
        </button>
        <div class="volume">
          <Icon name="vol" />
          <Bar percent={volume} cyan thick />
          <span class="volume-number">{volume}</span>
        </div>
        <button class="step" aria-label="音量加" disabled={volume >= 100} onClick={() => ctx.run(() => api.volume(volume + 10))}>
          <Icon name="plus" size={24} />
        </button>
      </div>
    </div>
  );
}
