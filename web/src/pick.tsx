import { useEffect, useRef, useState } from "preact/hooks";
import { api } from "./api";
import { Header, type Ctx } from "./app";
import { Icon } from "./icons";
import { NowBar, SongRow } from "./songs";
import type { ChartDetail, ChartInfo, SearchMode, Song } from "./types";

type View =
  | { name: "home" }
  | { name: "results"; q: string }
  | { name: "chart"; id: string }
  | { name: "favorites" };

const MODES: SearchMode[] = ["伴奏", "KTV", "原唱"];

/**
 * The "点歌" tab: search, song lists and their results. Views are pushed onto the browser
 * history so the phone's back gesture steps back through them instead of leaving the page.
 */
export function PickTab({ ctx, onNickname }: { ctx: Ctx; onNickname: () => void }) {
  const [view, setView] = useState<View>(() => (history.state?.view as View) ?? { name: "home" });
  const [query, setQuery] = useState("");
  const [mode, setMode] = useState<SearchMode>("伴奏");

  useEffect(() => {
    const onPop = (e: PopStateEvent) => {
      const next = (e.state?.view as View) ?? { name: "home" };
      setView(next);
      // The search box shows what the visible results are for, and is empty on the home view.
      setQuery(next.name === "results" ? next.q : "");
    };
    addEventListener("popstate", onPop);
    return () => removeEventListener("popstate", onPop);
  }, []);

  const go = (next: View) => {
    // Searching again from the results replaces them. Stacking every search would make
    // "back" walk through all of them before reaching the previous view.
    if (view.name === "results" && next.name === "results") history.replaceState({ view: next }, "");
    else history.pushState({ view: next }, "");
    setView(next);
    document.querySelector(".screen")?.scrollTo(0, 0);
  };
  const back = () => history.back();

  const search = (text: string) => {
    const q = text.trim();
    if (!q) return;
    setQuery(q);
    go({ name: "results", q });
  };

  const searchBox = (
    <SearchBox
      value={query}
      onInput={setQuery}
      onSubmit={search}
      mode={mode}
      onMode={(m) => setMode(m === mode ? "" : m)}
    />
  );

  return (
    <>
      <div class="content">
        {view.name === "home" && (
          <>
            <Header ctx={ctx} onNickname={onNickname} />
            {searchBox}
            <Home ctx={ctx} onChart={(id) => go({ name: "chart", id })} onFavorites={() => go({ name: "favorites" })} />
          </>
        )}
        {view.name === "results" && (
          <>
            <Header ctx={ctx} onNickname={onNickname} onBack={back} title="搜索" />
            {searchBox}
            <Results q={view.q} mode={mode} ctx={ctx} />
          </>
        )}
        {view.name === "chart" && <Chart id={view.id} ctx={ctx} onNickname={onNickname} onBack={back} onSearch={search} />}
        {view.name === "favorites" && (
          <>
            <Header ctx={ctx} onNickname={onNickname} onBack={back} title="我的收藏" />
            {ctx.favorites.length === 0 ? (
              <p class="empty">还没有收藏。点歌曲的封面或标题，可以把它加进收藏。</p>
            ) : (
              <ul class="list">{ctx.favorites.map((s) => <SongRow key={s.videoId} song={s} ctx={ctx} />)}</ul>
            )}
          </>
        )}
      </div>
      <div class="dock">
        <NowBar ctx={ctx} />
      </div>
    </>
  );
}

function SearchBox(props: { value: string; onInput: (v: string) => void; onSubmit: (v: string) => void; mode: SearchMode; onMode: (m: SearchMode) => void }) {
  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [focused, setFocused] = useState(false);
  const latest = useRef(0);

  // Ask for suggestions a moment after typing stops; ignore answers that arrive out of order.
  useEffect(() => {
    const q = props.value.trim();
    if (!q || !focused) {
      setSuggestions([]);
      return;
    }
    const ticket = ++latest.current;
    const timer = setTimeout(() => {
      api.suggest(q).then((list) => ticket === latest.current && setSuggestions(list)).catch(() => {});
    }, 250);
    return () => clearTimeout(timer);
  }, [props.value, focused]);

  const submit = (text: string) => {
    setSuggestions([]);
    (document.activeElement as HTMLElement | null)?.blur();
    props.onSubmit(text);
  };

  return (
    <div class="search-area">
      <form
        class="search glow-soft"
        role="search"
        onSubmit={(e) => {
          e.preventDefault();
          submit(props.value);
        }}
      >
        <Icon name="search" />
        <input
          type="search"
          enterkeyhint="search"
          placeholder="搜歌名、歌手"
          aria-label="搜索歌曲"
          autocomplete="off"
          value={props.value}
          onInput={(e) => props.onInput((e.currentTarget as HTMLInputElement).value)}
          onFocus={() => setFocused(true)}
          // Delay so a tap on a suggestion lands before the list disappears.
          onBlur={() => setTimeout(() => setFocused(false), 150)}
        />
        {props.value && (
          <button type="button" class="icon-btn clear" aria-label="清空" onClick={() => props.onInput("")}>
            <Icon name="x" size={18} />
          </button>
        )}
      </form>
      {suggestions.length > 0 && (
        <ul class="suggest">
          {suggestions.map((s) => (
            <li key={s}>
              <button
                onClick={() => {
                  props.onInput(s);
                  submit(s);
                }}
              >
                <Icon name="search" size={16} />
                {s}
              </button>
            </li>
          ))}
        </ul>
      )}
      <div class="chips" role="group" aria-label="搜索时附加的关键词">
        {MODES.map((m) => (
          <button key={m} class={props.mode === m ? "chip on" : "chip"} aria-pressed={props.mode === m} onClick={() => props.onMode(m)}>
            {m}
          </button>
        ))}
      </div>
    </div>
  );
}

function Home({ ctx, onChart, onFavorites }: { ctx: Ctx; onChart: (id: string) => void; onFavorites: () => void }) {
  const [charts, setCharts] = useState<ChartInfo[]>([]);
  const [recent, setRecent] = useState<Song[]>([]);

  useEffect(() => {
    api.charts().then(setCharts).catch(() => {});
  }, []);
  // The recent list changes whenever a song starts, so refresh it with the current song.
  useEffect(() => {
    api.history().then((h) => setRecent(h.recent.slice(0, 5))).catch(() => {});
  }, [ctx.state.now?.item.id]);

  return (
    <>
      <h2 class="section">歌单</h2>
      <div class="grid">
        {charts.map((c) => (
          <button key={c.id} class="card" onClick={() => onChart(c.id)}>
            <span class="card-text">
              <span class="card-name">{c.name}</span>
              <span class="card-sub">{c.subtitle}</span>
            </span>
            <Icon name="chev" size={18} />
          </button>
        ))}
        <button class="card" onClick={onFavorites}>
          <span class="card-text">
            <span class="card-name">我的收藏</span>
            <span class="card-sub">{ctx.favorites.length} 首</span>
          </span>
          <Icon name="chev" size={18} />
        </button>
      </div>
      {recent.length > 0 && (
        <>
          <h2 class="section">最近唱过</h2>
          <ul class="list">{recent.map((s) => <SongRow key={s.videoId} song={s} ctx={ctx} />)}</ul>
        </>
      )}
    </>
  );
}

function Results({ q, mode, ctx }: { q: string; mode: SearchMode; ctx: Ctx }) {
  const [data, setData] = useState<{ query: string; results: Song[] } | null>(null);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let current = true;
    setData(null);
    setError("");
    api.search(q, mode)
      .then((d) => current && setData(d))
      .catch((e: Error) => current && setError(e.message || "搜索失败"));
    return () => {
      current = false;
    };
  }, [q, mode, attempt]);

  if (error) {
    return (
      <div class="empty">
        <p>搜索失败：{error}</p>
        <button class="btn outline" onClick={() => setAttempt((n) => n + 1)}>重试</button>
      </div>
    );
  }
  if (!data) return <p class="empty" role="status">搜索中…</p>;
  if (data.results.length === 0) return <p class="empty">没有找到“{data.query}”。换个关键词，或者取消上面的“{mode}”再试。</p>;
  return (
    <>
      <p class="hint">实际搜索：{data.query}</p>
      <ul class="list">{data.results.map((s) => <SongRow key={s.videoId} song={s} ctx={ctx} />)}</ul>
    </>
  );
}

/** An artist's picture in a circle; the first character of the name stands in when there is none. */
function Avatar({ name, image }: { name: string; image: string }) {
  const [broken, setBroken] = useState(false);
  return (
    <span class="avatar" aria-hidden="true">
      {image && !broken ? <img src={image} alt="" loading="lazy" referrerpolicy="no-referrer" onError={() => setBroken(true)} /> : <span class="avatar-letter">{[...name][0]}</span>}
    </span>
  );
}

function Chart(props: { id: string; ctx: Ctx; onNickname: () => void; onBack: () => void; onSearch: (q: string) => void }) {
  const [detail, setDetail] = useState<ChartDetail | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    setDetail(null);
    setError(false);
    api.chart(props.id).then(setDetail).catch(() => setError(true));
  }, [props.id]);

  const header = <Header ctx={props.ctx} onNickname={props.onNickname} onBack={props.onBack} title={detail?.info.name ?? "歌单"} />;
  if (error) return <>{header}<p class="empty">歌单加载失败，请返回重试。</p></>;
  if (!detail) return <>{header}<p class="empty" role="status">加载中…</p></>;

  if (detail.songs.length > 0) {
    return (
      <>
        {header}
        <p class="hint">按你家点歌次数排序</p>
        <ul class="list">{detail.songs.map((s) => <SongRow key={s.videoId} song={s} ctx={props.ctx} />)}</ul>
      </>
    );
  }
  if (detail.entries.length === 0) {
    return <>{header}<p class="empty">{props.id === "home" ? "还没有点歌记录。唱过几首之后，这里会列出你家最常唱的歌。" : "这个歌单暂时是空的。"}</p></>;
  }
  if (detail.info.kind === "artists") {
    return (
      <>
        {header}
        <p class="hint">点歌手的名字，搜他的歌</p>
        <div class="artist-grid">
          {detail.entries.map((e) => (
            <button key={e.title} class="artist" onClick={() => props.onSearch(e.title)}>
              <Avatar name={e.title} image={e.image} />
              <span class="artist-name">{e.title}</span>
            </button>
          ))}
        </div>
      </>
    );
  }
  return (
    <>
      {header}
      <p class="hint">{detail.updatedAt > 0 ? "Apple Music 播放排行 · " : ""}点一首，去找它的伴奏版</p>
      <ol class="rank-list">
        {detail.entries.map((e, i) => (
          <li key={`${e.title}-${i}`}>
            <button class="rank-row" onClick={() => props.onSearch(`${e.title} ${e.artist}`.trim())}>
              <span class={i < 3 ? "rank hot" : "rank"}>{i + 1}</span>
              <span class="song-text">
                <span class="song-title">{e.title}</span>
                {e.artist && <span class="song-meta"><span class="ellipsis">{e.artist}</span></span>}
              </span>
              <span class="find">找歌<Icon name="chev" size={16} /></span>
            </button>
          </li>
        ))}
      </ol>
    </>
  );
}
