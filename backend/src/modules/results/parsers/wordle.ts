import { SCORING } from '../../../config/scoring.js';
import { parseNumber, type GameParser } from './types.js';

/**
 * Wordle (NYT). VERIFIED format (stable since 2022):
 *
 *   Wordle 1,234 3/6*
 *
 *   (one emoji row per guess: black/white, yellow and green squares)
 *
 * `*` marks hard mode; `X/6` is a failure. The number may have a thousands separator.
 * `\bWordle` does not match "#Worldle" (different spelling), so the two parsers never collide.
 */
const HEADER = /\bWordle\s+(\d[\d,.]*)\s+([1-6X])\/6(\*)?/i;

export const wordleParser: GameParser = {
  gameIds: ['wordle'],
  parse(text) {
    const m = HEADER.exec(text);
    if (!m) return null;
    const puzzleNumber = parseNumber(m[1]!);
    if (puzzleNumber === null) return null;
    const failed = m[2]!.toUpperCase() === 'X';
    const guesses = failed ? null : Number(m[2]);
    const t = SCORING.wordle;
    return {
      puzzleNumber,
      puzzleDate: null,
      puzzleKey: String(puzzleNumber),
      rawScore: { guesses, maxGuesses: 6, solved: !failed, hardMode: m[3] === '*' },
      normalizedScore: failed ? t.fail : (t.byGuess[guesses! - 1] ?? t.fail),
      summary: `${failed ? 'X' : guesses}/6${m[3] ? '*' : ''}`,
    };
  },
};
