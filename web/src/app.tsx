import { useCallback, useEffect, useMemo, useRef, useState } from "preact/hooks";
import { api, connect } from "./api";
import { Icon } from "./icons";
import { PickTab } from "./pick";
import { QueueTab } from "./queue";
import { RemoteTab } from "./remote";
import { NicknameSheet, SongSheet } from "./sheets";
import { emptyState, type AppState, type Song } from "./types";
import { loadFavorites, loadNickname, saveNickname, toggleFavorite } from "./util";

type Tab = "pick" | "queue" | "remote";
interface Toast { id: number; text: string; kind: "add" | "error" | "info" }

/** What every screen needs: the TV's state plus the few actions shared across tabs. */
export interface Ctx {
  state: AppState;
  nickname: string;
  favorites: Song[];
  /** Video ids that are playing or waiting, used to show "已点" instead of offering the song again. */
  queued: Set<string>;
  addSong: (song: Song, next: boolean) => void;
  toggleFav: (song: Song) => void;
  openSong: (song: Song) => void;
  /** Runs a server call and shows a toast if it fails. */
  run: (action: () => Promise<unknown>) => void;
  toast: (text: string, kind?: Toast["kind"]) => void;
  goTab: (tab: Tab) => void;
}

export function App() {
  const [state, setState] = useState<AppState>(emptyState);
  const [online, setOnline] = useState(true);
  const [tab, setTab] = useState<Tab>("pick");
  const [nickname, setNickname] = useState(() => loadNickname());
  const [favorites, setFavorites] = useState<Song[]>(() => loadFavorites());
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [nickOpen, setNickOpen] = useState(false);
  const [songOpen, setSongOpen] = useState<Song | null>(null);
  const nextToast = useRef(1);

  const toast = useCallback((text: string, kind: Toast["kind"] = "info") => {
    const id = nextToast.current++;
    setToasts((list) => [...list.slice(-2), { id, text, kind }]);
    setTimeout(() => setToasts((list) => list.filter((t) => t.id !== id)), 3200);
  }, []);

  // The nickname is read through a ref so that changing it does not reopen the connection.
  const nicknameRef = useRef(nickname);
  nicknameRef.current = nickname;

  useEffect(
    () =>
      connect(
        setState,
        (n) => {
          // Your own song already shows "已点" on its row; only announce what other people add.
          if (n.kind === "add" && n.by === nicknameRef.current) return;
          toast(n.by ? `${n.by} ${n.text}` : n.text, n.kind);
        },
        setOnline,
      ),
    [toast],
  );

  const run = useCallback(
    (action: () => Promise<unknown>) => {
      action().catch((e: Error) => toast(e.message || "操作失败", "error"));
    },
    [toast],
  );

  const queued = useMemo(() => {
    const ids = new Set(state.queue.map((q) => q.song.videoId));
    if (state.now) ids.add(state.now.item.song.videoId);
    return ids;
  }, [state.queue, state.now]);

  const ctx: Ctx = {
    state,
    nickname,
    favorites,
    queued,
    addSong: (song, next) => run(() => api.add(song, nickname, next)),
    toggleFav: (song) => setFavorites(toggleFavorite(song)),
    openSong: setSongOpen,
    run,
    toast,
    goTab: setTab,
  };

  const tabs: { id: Tab; label: string; icon: "mic" | "list" | "remote" }[] = [
    { id: "pick", label: "点歌", icon: "mic" },
    { id: "queue", label: "已点", icon: "list" },
    { id: "remote", label: "遥控", icon: "remote" },
  ];

  return (
    <div class="shell">
      {!online && <div class="offline" role="status">和电视断开了，正在重连…</div>}

      <main class="screen">
        {tab === "pick" && <PickTab ctx={ctx} onNickname={() => setNickOpen(true)} />}
        {tab === "queue" && <QueueTab ctx={ctx} onNickname={() => setNickOpen(true)} />}
        {tab === "remote" && <RemoteTab ctx={ctx} onNickname={() => setNickOpen(true)} />}
      </main>

      <nav class="tabbar" aria-label="主导航">
        {tabs.map((t) => (
          <button key={t.id} class={tab === t.id ? "tab on" : "tab"} aria-current={tab === t.id ? "page" : undefined} onClick={() => setTab(t.id)}>
            <Icon name={t.icon} size={22} />
            {t.label}
            {t.id === "queue" && state.queue.length > 0 && <span class="count">{state.queue.length}</span>}
          </button>
        ))}
      </nav>

      <div class="toasts" aria-live="polite">
        {toasts.map((t) => (
          <div key={t.id} class={`toast ${t.kind}`}>{t.text}</div>
        ))}
      </div>

      {nickOpen && (
        <NicknameSheet
          current={nickname}
          onClose={() => setNickOpen(false)}
          onSave={(name) => {
            setNickname(saveNickname(name));
            setNickOpen(false);
          }}
        />
      )}
      {songOpen && <SongSheet song={songOpen} ctx={ctx} onClose={() => setSongOpen(null)} />}
    </div>
  );
}

export function NickButton({ name, onClick }: { name: string; onClick: () => void }) {
  return (
    <button class="nick" onClick={onClick} aria-label={`昵称：${name}，点击修改`}>
      {name}
    </button>
  );
}

export function Header({ title, ctx, onNickname, onBack }: { title?: string; ctx: Ctx; onNickname: () => void; onBack?: () => void }) {
  return (
    <header class="header">
      {onBack && (
        <button class="icon-btn back" aria-label="返回" onClick={onBack}>
          <Icon name="back" size={22} />
        </button>
      )}
      {title ? <h1 class="title">{title}</h1> : <h1 class="brand">HOME KTV</h1>}
      <NickButton name={ctx.nickname} onClick={onNickname} />
    </header>
  );
}
