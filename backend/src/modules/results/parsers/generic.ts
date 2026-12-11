import { SCORING } from '../../../config/scoring.js';
import { formatClock, parseClock, type ParsedShare } from './types.js';

/**
 * Fallback for games whose share format is unknown (Krillion, Noillirk, Minellion, Cut the Shape,
 * Poople, Minute Cryptic, neal.fun games). Any non-blank text counts as proof of completion and
 * earns a flat participation score (SCORING.genericParticipation). We do not guess a puzzle id:
 * the key is the player's game-day, so one generic result per game per day.
 *
 * Hints we can cheaply see (a time, an "a/b" ratio) are kept in `rawScore` for when a real
 * parser is written, but they do not change the score.
 */
export function parseGeneric(text: string): ParsedShare | null {
  const trimmed = text.trim();
  if (!trimmed) return null;
  const rawScore: Record<string, unknown> = { generic: true };
  const time = /(?<![\d:])((?:\d{1,2}:)?\d{1,3}:\d{2})(?![\d:])/.exec(trimmed);
  const seconds = time ? parseClock(time[1]!) : null;
  if (seconds !== null) rawScore.seconds = seconds;
  const ratio = /(?<![\d/])(\d{1,4})\s*\/\s*(\d{1,4})(?![\d/])/.exec(trimmed);
  if (ratio) rawScore.ratio = [Number(ratio[1]), Number(ratio[2])];
  return {
    puzzleNumber: null,
    puzzleDate: null,
    puzzleKey: null,
    rawScore,
    normalizedScore: SCORING.genericParticipation,
    summary: seconds !== null ? formatClock(seconds) : 'Completed',
  };
}
