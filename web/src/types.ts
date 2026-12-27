// These mirror the Kotlin models in core/src/main/kotlin/homektv/core/Model.kt.

export interface Song {
  videoId: string;
  title: string;
  channel: string;
  durationSec: number;
  thumbnail: string;
  tag: string;
}

export type ItemStatus = "QUEUED" | "PREPARING" | "READY" | "FAILED";

export interface QueueItem {
  id: string;
  song: Song;
  by: string;
  status: ItemStatus;
  progress: number;
}

export interface NowPlaying {
  item: QueueItem;
  phase: "PREPARING" | "PLAYING";
  paused: boolean;
  positionMs: number;
  durationMs: number;
}

export interface AppState {
  now: NowPlaying | null;
  queue: QueueItem[];
  pitch: number;
  volume: number;
  rev: number;
}

export interface Notice {
  kind: "add" | "error";
  text: string;
  by: string;
}

export interface ChartInfo {
  id: string;
  name: string;
  subtitle: string;
  kind: "songs" | "artists";
}

export interface ChartEntry {
  title: string;
  artist: string;
  /** A picture of the artist; empty when none is known. */
  image: string;
}

export interface ChartDetail {
  info: ChartInfo;
  entries: ChartEntry[];
  updatedAt: number;
  songs: Song[];
}

export type SearchMode = "伴奏" | "KTV" | "原唱" | "";

export const emptyState: AppState = { now: null, queue: [], pitch: 0, volume: 100, rev: 0 };

/** Songs downloaded onto the TV: how many, and their total size in bytes. */
export interface CacheInfo {
  songs: number;
  bytes: number;
}
