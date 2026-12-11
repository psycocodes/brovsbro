import type { TimeCurve } from '../../../config/scoring.js';
import { MONTHS, formatClock, parseClock, scoreForSeconds, toIso, type ParsedShare } from './types.js';

/** "... in 1:02:03!" (preferred) or any clock-looking token as a fallback. */
const TIME_AFTER_IN = /\bin\s+((?:\d{1,2}:)?\d{1,3}:\d{2})\b/i;
const ANY_TIME = /(?<![\d:])((?:\d{1,2}:)?\d{1,3}:\d{2})(?![\d:])/;

export function extractSeconds(text: string): number | null {
  const m = TIME_AFTER_IN.exec(text) ?? ANY_TIME.exec(text);
  return m ? parseClock(m[1]!) : null;
}

/** Finds a puzzle date: M/D/YYYY (US, as NYT prints it), "Month D, YYYY", or ISO. */
export function extractDate(text: string): string | null {
  const us = /\b(\d{1,2})\/(\d{1,2})\/(\d{4})\b/.exec(text);
  if (us) {
    const iso = toIso(Number(us[3]), Number(us[1]), Number(us[2]));
    if (iso) return iso;
  }
  const iso = /\b(\d{4})-(\d{2})-(\d{2})\b/.exec(text);
  if (iso) {
    const v = toIso(Number(iso[1]), Number(iso[2]), Number(iso[3]));
    if (v) return v;
  }
  const long = /\b([A-Za-z]{3,9})\.?\s+(\d{1,2}),?\s+(\d{4})\b/.exec(text);
  if (long) {
    const month = MONTHS[long[1]!.slice(0, 3).toLowerCase()];
    if (month) return toIso(Number(long[3]), month, Number(long[2]));
  }
  return null;
}

/** Shared by NYT Mini and NYT Crossword: a solve time, optionally dated. */
export function timedResult(text: string, curve: TimeCurve): ParsedShare | null {
  const seconds = extractSeconds(text);
  if (seconds === null) return null;
  const puzzleDate = extractDate(text);
  return {
    puzzleNumber: null,
    puzzleDate,
    puzzleKey: puzzleDate,
    rawScore: { seconds, time: formatClock(seconds) },
    normalizedScore: scoreForSeconds(seconds, curve),
    summary: formatClock(seconds),
  };
}
