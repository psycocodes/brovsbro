import type { ResetRule } from '../config/games.js';

const DAY_MS = 86_400_000;

export const isTimeZone = (tz: string): boolean => {
  try {
    new Intl.DateTimeFormat('en', { timeZone: tz });
    return true;
  } catch {
    return false;
  }
};

/** "YYYY-MM-DD" for the UTC calendar date of `d`. */
export function utcDate(d: Date): string {
  return d.toISOString().slice(0, 10);
}

/** "YYYY-MM-DD" of `d` on the wall clock of IANA zone `tz` (falls back to UTC if invalid/null). */
export function localDate(d: Date, tz: string | null | undefined): string {
  if (!tz || !isTimeZone(tz)) return utcDate(d);
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: tz,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(d);
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? '';
  return `${get('year')}-${get('month')}-${get('day')}`;
}

/** Adds (or subtracts) whole days to an ISO date string. */
export function addDays(iso: string, n: number): string {
  return utcDate(new Date(Date.parse(`${iso}T00:00:00Z`) + n * DAY_MS));
}

/** Whole days from `a` to `b` (positive when b is later). */
export function daysBetween(a: string, b: string): number {
  return Math.round((Date.parse(`${b}T00:00:00Z`) - Date.parse(`${a}T00:00:00Z`)) / DAY_MS);
}

/** True for a real calendar date written "YYYY-MM-DD". */
export function isIsoDate(s: string): boolean {
  return /^\d{4}-\d{2}-\d{2}$/.test(s) && utcDate(new Date(`${s}T00:00:00Z`)) === s;
}

/**
 * The game-day label ("YYYY-MM-DD") that `now` falls in for a game's reset rule.
 * - LOCAL_MIDNIGHT: the player's local calendar date (`tz`, UTC if unknown).
 * - UTC_AT HH:MM: the UTC date of (now - HH:MM), so before the reset time it is still "yesterday".
 */
export function gameDayFor(rule: ResetRule, now: Date, tz: string | null | undefined): string {
  if (rule.type === 'LOCAL_MIDNIGHT') return localDate(now, tz);
  const [h = '0', m = '0'] = rule.time.split(':');
  const offsetMs = (Number(h) * 60 + Number(m)) * 60_000;
  return utcDate(new Date(now.getTime() - offsetMs));
}

/** Start (00:00 UTC) of the UTC day containing `d`. */
export function startOfUtcDay(d: Date): Date {
  return new Date(Date.parse(`${utcDate(d)}T00:00:00Z`));
}
