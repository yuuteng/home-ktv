import type { Song } from "./types";

const ADJECTIVES = ["麦霸", "跑调", "深情", "高音", "低音", "摇滚", "抒情", "嗨翻", "破音", "气氛", "金嗓", "即兴", "夜猫", "热场", "安可"];
const NOUNS = ["小熊", "海豚", "猫头鹰", "柯基", "企鹅", "考拉", "狐狸", "水獭", "熊猫", "刺猬", "鹦鹉", "兔子", "老虎", "仓鼠", "鲸鱼"];

/** A two-word nickname such as "麦霸小熊", so nobody has to type one before queueing a song. */
export function randomNickname(random: () => number = Math.random): string {
  const pick = (list: string[]) => list[Math.floor(random() * list.length)];
  return pick(ADJECTIVES) + pick(NOUNS);
}

const NICK_KEY = "ktv.nickname";
const FAV_KEY = "ktv.favorites";

/** Returns the saved nickname, creating and saving a random one on the first visit. */
export function loadNickname(storage: Storage = localStorage): string {
  const saved = storage.getItem(NICK_KEY)?.trim();
  if (saved) return saved;
  const fresh = randomNickname();
  storage.setItem(NICK_KEY, fresh);
  return fresh;
}

export function saveNickname(name: string, storage: Storage = localStorage): string {
  const clean = name.trim().slice(0, 12) || randomNickname();
  storage.setItem(NICK_KEY, clean);
  return clean;
}

export function loadFavorites(storage: Storage = localStorage): Song[] {
  try {
    const list = JSON.parse(storage.getItem(FAV_KEY) ?? "[]");
    return Array.isArray(list) ? list : [];
  } catch {
    return [];
  }
}

/** Adds the song to favourites, or removes it if it is already there. Newest first. */
export function toggleFavorite(song: Song, storage: Storage = localStorage): Song[] {
  const current = loadFavorites(storage);
  const next = current.some((s) => s.videoId === song.videoId) ? current.filter((s) => s.videoId !== song.videoId) : [song, ...current];
  storage.setItem(FAV_KEY, JSON.stringify(next));
  return next;
}

export function formatTime(totalSeconds: number): string {
  const s = Math.max(0, Math.floor(totalSeconds));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/**
 * Where a dragged queue row should land. [offsetY] is how far the finger has moved from where
 * the drag started; each row occupies [rowHeight] pixels including the gap below it.
 */
export function dropIndex(fromIndex: number, offsetY: number, rowHeight: number, count: number): number {
  const moved = Math.round(offsetY / rowHeight);
  return Math.min(Math.max(fromIndex + moved, 0), count - 1);
}

/** How far each row other than the dragged one must shift to open a gap at [toIndex]. */
export function shiftFor(index: number, fromIndex: number, toIndex: number, rowHeight: number): number {
  if (fromIndex < toIndex && index > fromIndex && index <= toIndex) return -rowHeight;
  if (fromIndex > toIndex && index < fromIndex && index >= toIndex) return rowHeight;
  return 0;
}

export function pitchLabel(pitch: number): string {
  if (pitch === 0) return "原调";
  return pitch > 0 ? `比原调高 ${pitch} 个半音` : `比原调低 ${-pitch} 个半音`;
}

/** 1536000 -> "1.5 MB". Song caches are megabytes to gigabytes, so nothing smaller is shown. */
export function formatSize(bytes: number): string {
  const mb = bytes / (1024 * 1024);
  if (mb >= 1024) return `${(mb / 1024).toFixed(1)} GB`;
  return `${mb >= 10 ? Math.round(mb) : mb.toFixed(1)} MB`;
}
