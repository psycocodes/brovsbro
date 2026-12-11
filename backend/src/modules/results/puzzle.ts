import { PUZZLE_DAY_TOLERANCE, PUZZLE_EPOCHS } from '../../config/scoring.js';
import { addDays, daysBetween } from '../../lib/time.js';
import type { ParsedShare } from './parsers/index.js';

const MAX_PUZZLE_NUMBER = 100_000;

/** The date a numbered puzzle went live, or null for an unnumbered game / impossible number. */
export function puzzleDateFor(gameId: string, puzzleNumber: number): string | null {
  const e = PUZZLE_EPOCHS[gameId];
  if (!e) return null;
  const offset = puzzleNumber - e.firstNumber;
  if (offset < 0 || offset > MAX_PUZZLE_NUMBER) return null;
  return addDays(e.epoch, offset);
}

export interface ResolvedPuzzle {
  /** Unique-per-puzzle key stored with the result. */
  puzzleKey: string;
  /** Game-day the result counts for. */
  gameDay: string;
}

/**
 * Maps a parsed result onto a puzzle and checks it is "today's" (within PUZZLE_DAY_TOLERANCE days
 * of the player's game-day, to allow timezone skew). Returns null for a wrong puzzle.
 * - dated/numbered with a known epoch: validated, counted on the puzzle's own date.
 * - numbered with no known epoch: key is the number, not validated, counted on the player's day.
 * - nothing identifying (NYT times without a date, generic): counted on the player's day.
 */
export function resolvePuzzle(gameId: string, parsed: ParsedShare, playerDay: string): ResolvedPuzzle | null {
  let date = parsed.puzzleDate;
  if (parsed.puzzleNumber !== null && PUZZLE_EPOCHS[gameId]) {
    date = puzzleDateFor(gameId, parsed.puzzleNumber);
    if (!date) return null;
  }
  if (date) {
    if (Math.abs(daysBetween(playerDay, date)) > PUZZLE_DAY_TOLERANCE) return null;
    return { puzzleKey: parsed.puzzleKey ?? date, gameDay: date };
  }
  return { puzzleKey: parsed.puzzleKey ?? playerDay, gameDay: playerDay };
}
