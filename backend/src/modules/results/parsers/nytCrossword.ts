import { SCORING } from '../../../config/scoring.js';
import { timedResult } from './nytShared.js';
import type { GameParser } from './types.js';

/**
 * NYT daily Crossword. UNVERIFIED wording; the share text is a sentence with the solve time, along the lines of
 *
 *   I solved the Friday 12/11/2026 New York Times Crossword in 12:34! https://www.nytimes.com/crosswords/game/daily
 *
 * Needs the word "Crossword" and not "Mini" (the Mini has its own parser) plus a clock time
 * (`M:SS`, `MM:SS` or `H:MM:SS`). Dates and the lenient bare-time mode behave as for the Mini.
 */
export const nytCrosswordParser: GameParser = {
  gameIds: ['nyt-crossword'],
  parse(text, lenient = false) {
    if (/\bMini\b/i.test(text)) return null;
    if (!/\bCrossword\b/i.test(text) && !lenient) return null;
    return timedResult(text, SCORING.nytCrossword);
  },
};
