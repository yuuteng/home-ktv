import type { ComponentChildren } from "preact";
import { useEffect, useState } from "preact/hooks";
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
      {queued && <p class="hint">这首已经在队列里了，可以再点一次。</p>}
      <div class="sheet-actions">
        <button class="btn primary block" onClick={() => add(false)}>点歌，排到最后</button>
        <button class="btn outline block" onClick={() => add(true)}>
          <Icon name="top" size={18} />
          顶歌，下一首就唱
        </button>
        <button class="btn outline block" onClick={() => ctx.toggleFav(song)}>
          <Icon name="star" size={18} filled={favorite} />
          {favorite ? "取消收藏" : "加入收藏"}
        </button>
      </div>
    </Sheet>
  );
}
