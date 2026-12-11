import { SCORING } from '../../../config/scoring.js';
import { parseNumber, type GameParser } from './types.js';

/**
 * Worldle (worldle.teuteuf.fr). Format reconstructed from the public share output:
 *
 *   #Worldle #1780 (05.12.2026) 3/6 (100%)
 *   (emoji rows: coloured squares plus a direction arrow per guess)
 *   https://worldle.teuteuf.fr
 *
 * The parenthesised date is day.month.year in the player's locale and the percent is "how close
 * the last guess was"; both are optional and ignored. The puzzle number is what we key on.
 * `X/6` is a failure. Number format verified against third-party daily answer pages, the
 * exact emoji body is unverified.
 */
const HEADER = /#\s*Worldle\s+#\s*(\d[\d,.]*)(?:\s*\([^)]*\))?\s*([1-6X])\s*\/\s*6/i;

export const worldleParser: GameParser = {
  gameIds: ['worldle'],
  parse(text) {
    const m = HEADER.exec(text);
    if (!m) return null;
    const puzzleNumber = parseNumber(m[1]!);
    if (puzzleNumber === null) return null;
    const failed = m[2]!.toUpperCase() === 'X';
    const guesses = failed ? null : Number(m[2]);
    const t = SCORING.worldle;
    return {
      puzzleNumber,
      puzzleDate: null,
      puzzleKey: String(puzzleNumber),
      rawScore: { guesses, maxGuesses: 6, solved: !failed },
      normalizedScore: failed ? t.fail : (t.byGuess[guesses! - 1] ?? t.fail),
      summary: `${failed ? 'X' : guesses}/6`,
    };
  },
};
