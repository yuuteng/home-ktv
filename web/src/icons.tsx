const PATHS = {
  search: <><circle cx="11" cy="11" r="7" /><path d="M20 20l-3.5-3.5" /></>,
  note: <><path d="M9 18V5l10-2v13" /><circle cx="6" cy="18" r="3" /><circle cx="16" cy="16" r="3" /></>,
  top: <path d="M12 20V8M6 13l6-6 6 6M5 3h14" />,
  x: <path d="M6 6l12 12M18 6L6 18" />,
  shuffle: <path d="M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5" />,
  restart: <path d="M3 12a9 9 0 1 0 3-6.7M3 4v5h5" />,
  skip: <path d="M5 5l10 7-10 7V5zM19 5v14" />,
  mic: <><rect x="9" y="2" width="6" height="12" rx="3" /><path d="M5 11a7 7 0 0 0 14 0M12 18v4" /></>,
  list: <path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01" />,
  remote: <><rect x="7" y="2" width="10" height="20" rx="3" /><circle cx="12" cy="8" r="2" /><path d="M12 14v.01M12 18v.01" /></>,
  back: <path d="M15 5l-7 7 7 7" />,
  grip: <path d="M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01" />,
  minus: <path d="M5 12h14" />,
  plus: <path d="M12 5v14M5 12h14" />,
  chev: <path d="M9 5l7 7-7 7" />,
  vol: <path d="M4 9v6h4l5 4V5L8 9H4zM17 9a4 4 0 0 1 0 6" />,
  star: <path d="M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.500l6.1-.9L12 3z" />,
  play: <path d="M7 5l12 7-12 7V5z" />,
} as const;

export type IconName = keyof typeof PATHS | "pause";

/** Line icons drawn in the current text colour. They are decoration; buttons carry their own labels. */
export function Icon({ name, size = 20, weight = 2, filled = false }: { name: IconName; size?: number; weight?: number; filled?: boolean }) {
  if (name === "pause") {
    return (
      <svg width={size} height={size} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
        <rect x="6" y="5" width="4" height="14" rx="1" />
        <rect x="14" y="5" width="4" height="14" rx="1" />
      </svg>
    );
  }
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill={filled ? "currentColor" : "none"}
      stroke="currentColor"
      stroke-width={weight}
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      {PATHS[name]}
    </svg>
  );
}
