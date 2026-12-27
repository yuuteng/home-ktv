import { describe, expect, it } from "vitest";
import { dropIndex, formatTime, loadFavorites, loadNickname, pitchLabel, randomNickname, saveNickname, shiftFor, toggleFavorite } from "./util";
import type { Song } from "./types";

/** A minimal in-memory stand-in for localStorage. */
function memoryStorage(): Storage {
  const data = new Map<string, string>();
  return {
    getItem: (k) => data.get(k) ?? null,
    setItem: (k, v) => void data.set(k, v),
    removeItem: (k) => void data.delete(k),
    clear: () => data.clear(),
    key: () => null,
    get length() {
      return data.size;
    },
  };
}

const song = (id: string): Song => ({ videoId: id, title: id, channel: "", durationSec: 1, thumbnail: "", tag: "" });

describe("nickname", () => {
  it("builds a two-part name from the random source", () => {
    expect(randomNickname(() => 0)).toBe("麦霸小熊");
    expect(randomNickname(() => 0.999)).toBe("安可鲸鱼");
  });

  it("is created once and then remembered", () => {
    const storage = memoryStorage();
    const first = loadNickname(storage);
    expect(first.length).toBeGreaterThan(1);
    expect(loadNickname(storage)).toBe(first);
  });

  it("is trimmed, capped at 12 characters, and never left empty", () => {
    const storage = memoryStorage();
    expect(saveNickname("  老王  ", storage)).toBe("老王");
    expect(saveNickname("一二三四五六七八九十十一十二十三", storage)).toHaveLength(12);
    expect(saveNickname("   ", storage).length).toBeGreaterThan(1);
  });
});

describe("favorites", () => {
  it("toggles a song in and out, newest first", () => {
    const storage = memoryStorage();
    toggleFavorite(song("a"), storage);
    expect(toggleFavorite(song("b"), storage).map((s) => s.videoId)).toEqual(["b", "a"]);
    expect(toggleFavorite(song("a"), storage).map((s) => s.videoId)).toEqual(["b"]);
  });

  it("treats corrupt saved data as empty", () => {
    const storage = memoryStorage();
    storage.setItem("ktv.favorites", "{oops");
    expect(loadFavorites(storage)).toEqual([]);
  });
});

describe("formatting", () => {
  it("formats seconds as m:ss", () => {
    expect(formatTime(0)).toBe("0:00");
    expect(formatTime(65.9)).toBe("1:05");
    expect(formatTime(-3)).toBe("0:00");
  });

  it("describes the key shift", () => {
    expect(pitchLabel(0)).toBe("原调");
    expect(pitchLabel(2)).toBe("比原调高 2 个半音");
    expect(pitchLabel(-3)).toBe("比原调低 3 个半音");
  });
});

describe("drag reordering", () => {
  it("maps finger travel to a clamped row index", () => {
    expect(dropIndex(1, 0, 62, 5)).toBe(1);
    expect(dropIndex(1, 70, 62, 5)).toBe(2);
    expect(dropIndex(1, 30, 62, 5)).toBe(1);
    expect(dropIndex(1, -500, 62, 5)).toBe(0);
    expect(dropIndex(1, 5000, 62, 5)).toBe(4);
  });

  it("shifts the rows between the start and the target to open a gap", () => {
    // Dragging row 1 down to position 3: rows 2 and 3 move up.
    expect([0, 2, 3, 4].map((i) => shiftFor(i, 1, 3, 62))).toEqual([0, -62, -62, 0]);
    // Dragging row 3 up to position 1: rows 1 and 2 move down.
    expect([0, 1, 2, 4].map((i) => shiftFor(i, 3, 1, 62))).toEqual([0, 62, 62, 0]);
  });
});
