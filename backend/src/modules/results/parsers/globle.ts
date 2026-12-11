import { SCORING } from '../../../config/scoring.js';
import { MONTHS, toIso, type GameParser } from './types.js';

/**
 * Globle (globle-game.com). UNVERIFIED format, reconstructed from memory of the site's share
 * output and kept deliberately tolerant:
 *
 *   (globe emoji) Dec 11, 2026 (globe emoji)
 *   (fire emoji) 1 | Avg. Guesses: 5.0
 *   (one coloured square per guess, hot to cold)
 *   https://globle-game.com
 *
 * We need a Globle marker (globe-emoji header with a date, or the site URL / the word "Globle"),
 * and a guess count, taken from the number of coloured squares, else from "N guesses/tries".
 * Globle has unlimited guesses and no failure state, so every result is a solve.
 * Puzzle date comes from the header date ("Mon D, YYYY"); there is no puzzle number.
 */
const GLOBE_HEADER = /[\u{1F30D}\u{1F30E}\u{1F30F}]\s*([A-Za-z]{3,9})\.?\s+(\d{1,2}),?\s+(\d{4})/u;
const TILES = new Set(['🟥', '🟧', '🟨', '🟩', '⬜', '🟦', '⬛', '🟫', '🟪']);

export const globleParser: GameParser = {
  gameIds: ['globle'],
  parse(text) {
    const h = GLOBE_HEADER.exec(text);
    if (!h && !/globle/i.test(text)) return null;

    let puzzleDate: string | null = null;
    if (h) {
      const month = MONTHS[h[1]!.slice(0, 3).toLowerCase()];
      if (month) puzzleDate = toIso(Number(h[3]), month, Number(h[2]));
    }

    let tiles = 0;
    for (const line of text.split(/\r?\n/)) {
      const cells = Array.from(line.trim());
      if (cells.length > 0 && cells.every((c) => TILES.has(c))) tiles += cells.length;
    }
    let guesses = tiles;
    if (guesses === 0) {
      const g = /\b(\d{1,3})\s+(?:guesses|tries)\b/i.exec(text);
      guesses = g ? Number(g[1]) : 0;
    }
    if (guesses < 1) return null;

    const t = SCORING.globle;
    return {
      puzzleNumber: null,
      puzzleDate,
      puzzleKey: puzzleDate,
      rawScore: { guesses },
      normalizedScore: Math.max(t.floor, 100 - t.perExtraGuess * (guesses - 1)),
      summary: `${guesses} guess${guesses === 1 ? '' : 'es'}`,
    };
  },
};
