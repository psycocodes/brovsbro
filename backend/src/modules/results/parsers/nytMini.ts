import { SCORING } from '../../../config/scoring.js';
import { timedResult } from './nytShared.js';
import type { GameParser } from './types.js';

/**
 * NYT Mini. UNVERIFIED wording; the NYT share text is a sentence with the solve time, along the lines of
 *
 *   I solved the 12/11/2026 New York Times Mini Crossword in 0:42! https://www.nytimes.com/crosswords/game/mini
 *
 * We require the word "Mini" (so crossword text is not mistaken for it) and a clock time
 * (`M:SS` or `H:MM:SS`). A date in the text is used for puzzle-day validation; otherwise the
 * player's game-day is assumed. When the player submits explicitly for this game (`lenient`),
 * a bare time such as "0:42" is accepted too.
 */
export const nytMiniParser: GameParser = {
  gameIds: ['nyt-mini'],
  parse(text, lenient = false) {
    const mini = /\bMini\b/i.test(text);
    // Without the word "Mini", only a bare time is accepted, and not if it is clearly crossword text.
    if (!mini && (!lenient || /\bCrossword\b/i.test(text))) return null;
    return timedResult(text, SCORING.nytMini);
  },
};
