import type { TimeCurve } from '../../../config/scoring.js';

/** What a per-game parser extracts from raw share text. */
export interface ParsedShare {
  /**
   * The game's puzzle number, if it prints one (Wordle, Connections, Worldle). Mapped to a date
   * with PUZZLE_EPOCHS for "is this today's puzzle" validation.
   */
  puzzleNumber: number | null;
  /** An explicit puzzle date (YYYY-MM-DD) printed in the text, if any (Globle, NYT). */
  puzzleDate: string | null;
  /**
   * Stable key for the (user, game, puzzle) unique constraint: the puzzle number, else the date.
   * Null when the text carries neither; the service then uses the player's game-day.
   */
  puzzleKey: string | null;
  /** Game-specific raw score fields (guesses, mistakes, seconds, ...). Stored as score detail. */
  rawScore: Record<string, unknown>;
  /** 0..100, from the curves in config/scoring.ts. Points = this * game weight. */
  normalizedScore: number;
  /** Short display string, e.g. `3/6` or `0:42`. */
  summary: string;
}

export interface GameParser {
  /** Game ids this parser handles. */
  gameIds: readonly string[];
  /**
   * Returns null when the text is not this game's share format. `lenient` is only set when the
   * player explicitly submitted this game's text (never for cross-game "wrong game" detection), so
   * a parser may then accept looser input such as a bare time.
   */
  parse(text: string, lenient?: boolean): ParsedShare | null;
}

export const clamp = (n: number, lo = 0, hi = 100): number => Math.min(hi, Math.max(lo, n));

/** Piecewise-linear interpolation over a time curve. */
export function scoreForSeconds(seconds: number, curve: TimeCurve): number {
  const pts = curve.points;
  const first = pts[0];
  const last = pts[pts.length - 1];
  if (!first || !last) return curve.floor;
  if (seconds <= first[0]) return first[1];
  if (seconds > last[0]) return curve.floor;
  for (let i = 1; i < pts.length; i++) {
    const a = pts[i - 1]!;
    const b = pts[i]!;
    if (seconds <= b[0]) {
      const t = (seconds - a[0]) / (b[0] - a[0]);
      return Math.round(a[1] + (b[1] - a[1]) * t);
    }
  }
  return curve.floor;
}

/** "42" / "0:42" / "1:02:03" -> seconds, or null. */
export function parseClock(s: string): number | null {
  const m = /^(?:(\d{1,2}):)?(\d{1,3}):(\d{2})$/.exec(s.trim());
  if (!m) return null;
  const hours = m[1] ? Number(m[1]) : 0;
  const seconds = hours * 3600 + Number(m[2]) * 60 + Number(m[3]);
  return Number(m[3]) < 60 ? seconds : null;
}

export function formatClock(totalSeconds: number): string {
  const h = Math.floor(totalSeconds / 3600);
  const m = Math.floor((totalSeconds % 3600) / 60);
  const s = totalSeconds % 60;
  const ss = String(s).padStart(2, '0');
  return h > 0 ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
}

/** "1,234" / "1.234" / "1234" -> 1234. */
export function parseNumber(s: string): number | null {
  const n = Number(s.replace(/[,.\s]/g, ''));
  return Number.isSafeInteger(n) ? n : null;
}

export const MONTHS: Readonly<Record<string, number>> = {
  jan: 1, feb: 2, mar: 3, apr: 4, may: 5, jun: 6, jul: 7, aug: 8, sep: 9, oct: 10, nov: 11, dec: 12,
};

export function toIso(y: number, m: number, d: number): string | null {
  if (m < 1 || m > 12 || d < 1 || d > 31 || y < 2000 || y > 2100) return null;
  const iso = `${y}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
  // Reject overflow dates like 2026-02-31.
  return new Date(`${iso}T00:00:00Z`).toISOString().slice(0, 10) === iso ? iso : null;
}
