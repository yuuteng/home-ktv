import type { AppState, CacheInfo, ChartDetail, ChartInfo, Notice, SearchMode, Song } from "./types";

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(path, init);
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.error ?? `请求失败（${res.status}）`);
  }
  return res.json();
}

const post = <T>(path: string, body?: unknown) =>
  request<T>(path, {
    method: "POST",
    headers: body === undefined ? undefined : { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });

export const api = {
  state: () => request<AppState>("/api/state"),
  search: (q: string, mode: SearchMode) =>
    request<{ query: string; results: Song[] }>(`/api/search?q=${encodeURIComponent(q)}&mode=${encodeURIComponent(mode)}`),
  suggest: (q: string) => request<string[]>(`/api/suggest?q=${encodeURIComponent(q)}`),
  charts: () => request<ChartInfo[]>("/api/charts"),
  chart: (id: string) => request<ChartDetail>(`/api/charts/${id}`),
  history: () => request<{ recent: Song[] }>("/api/history"),

  add: (song: Song, by: string, next: boolean) => post("/api/queue", { song, by, next }),
  remove: (id: string) => request(`/api/queue/${id}`, { method: "DELETE" }),
  move: (id: string, to: number) => post(`/api/queue/${id}/move`, { to }),
  top: (id: string) => post(`/api/queue/${id}/top`),
  shuffle: () => post("/api/queue/shuffle"),
  clear: () => post("/api/queue/clear"),

  cache: () => request<CacheInfo>("/api/cache"),
  clearCache: () => post<CacheInfo>("/api/cache/clear"),
  /** The picture of a song that is downloaded on the TV, served from the TV's own disk. */
  videoUrl: (videoId: string) => `/api/video/${videoId}`,
  previewHlsUrl: (videoId: string) => `/api/preview/${videoId}/hls.m3u8`,
  previewUrl: (videoId: string, kind: "video" | "audio", attempt = 0) => `/api/preview/${videoId}?kind=${kind}&try=${attempt}`,

  skip: () => post("/api/player/skip"),
  pause: () => post("/api/player/pause"),
  resume: () => post("/api/player/resume"),
  restart: () => post("/api/player/restart"),
  seek: (ms: number) => post("/api/player/seek", { value: Math.round(ms) }),
  /** [item] is the queue item the key is for, so a late request cannot change the next song. */
  pitch: (value: number, item?: string) => post("/api/player/pitch", { value, item }),
  volume: (value: number) => post("/api/player/volume", { value }),
};

/**
 * Keeps a WebSocket to the TV open and reports every state snapshot and notice. The TV sends
 * whole snapshots, so after a dropped connection the next message is all that is needed to
 * catch up. Returns a function that closes it.
 */
export function connect(onState: (s: AppState) => void, onNotice: (n: Notice) => void, onOnline: (online: boolean) => void): () => void {
  let socket: WebSocket | null = null;
  let closed = false;
  let retry = 0;
  let timer: ReturnType<typeof setTimeout> | undefined;

  const open = () => {
    if (closed) return;
    const scheme = location.protocol === "https:" ? "wss" : "ws";
    socket = new WebSocket(`${scheme}://${location.host}/ws`);
    socket.onopen = () => {
      retry = 0;
      onOnline(true);
    };
    socket.onmessage = (event) => {
      const msg = JSON.parse(event.data);
      if (msg.type === "state") onState(msg.state);
      else if (msg.type === "notice") onNotice(msg.notice);
    };
    socket.onclose = () => {
      onOnline(false);
      if (closed) return;
      retry = Math.min(retry + 1, 5);
      timer = setTimeout(open, retry * 800);
    };
    socket.onerror = () => socket?.close();
  };

  // Phones suspend background tabs; reconnect at once when the page is shown again.
  const onVisible = () => {
    if (document.visibilityState === "visible" && socket?.readyState !== WebSocket.OPEN && socket?.readyState !== WebSocket.CONNECTING) {
      clearTimeout(timer);
      open();
    }
  };
  document.addEventListener("visibilitychange", onVisible);
  open();

  return () => {
    closed = true;
    clearTimeout(timer);
    document.removeEventListener("visibilitychange", onVisible);
    socket?.close();
  };
}
