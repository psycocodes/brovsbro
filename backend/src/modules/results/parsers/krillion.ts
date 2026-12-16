import { SCORING } from '../../../config/scoring.js';
import { clamp, parseNumber, type GameParser } from './types.js';

/**
 * Krillion (krillion.io). Format from two real shares captured 2026-12-16 (Asia/Kolkata; the
 * app's Share and Copy buttons give identical text):
 *
 *   Krillion #154 🦐
 *   355
 *
 *   🦑🦑🐟🐟🏮🐟🦑
 *
 * and, for the same puzzle with a low score:
 *
 *   Krillion #154 🦐
 *   100
 *
 *   ⬛⬛⬛🐟🫧🐟🐟
 *
 * Line 1: puzzle number, then 🦐, identical at 100 and 355 points, so it is branding and is ignored
 * (not a tier marker). Line 2: the score. Then one emoji per prompt (7 prompts). ⬛ is a missed
 * prompt (counted in `missedPrompts`); the other emoji are stored but not scored.
 *
 * Scoring: the game's results screen has five tiers, the top one ("One in a krillion") starting at
 * 450, so normalized = min(score / 450, 1) * 100 (SCORING.krillion.topTierScore). Third-party
 * guides say a prompt is worth at most 100, so 700 is only a plausibility limit: a score above it
 * is not a Krillion share.
 *
 * Tolerated: CRLF, a missing blank line, a thousands separator in the score, a trailing URL or
 * other trailing text, and a missing emoji row. A header without a score line is not parsed.
 *
 * Puzzle number to date rests on a single puzzle (both samples are #154) (see PUZZLE_EPOCHS.krillion): #154 on
 * 2026-12-16 gives #1 = 2026-07-16, consistent with the July 2026 launch. Re-check when a second
 * sample exists.
 */
const HEADER = /\bKrillion\s+#\s*(\d[\d,.]*)[^\r\n]*/i;
/** The score line: digits, optionally grouped with , . or a space (e.g. `1,234`). Nothing else. */
const SCORE_LINE = /^\d+(?:[,.\u00a0 ]\d{3})*$/;
/** A prompt the player missed. */
const MISSED = '⬛';
const EMOJI = /\p{Extended_Pictographic}/u;
const segmenter = new Intl.Segmenter('en', { granularity: 'grapheme' });

export const krillionParser: GameParser = {
  gameIds: ['krillion'],
  parse(text) {
    const header = HEADER.exec(text);
    if (!header) return null;
    const puzzleNumber = parseNumber(header[1]!);
    if (puzzleNumber === null) return null;

    // Everything after the header line, blank lines dropped.
    const rest = text
      .slice(header.index + header[0].length)
      .split(/\r?\n|\r/)
      .map((l) => l.trim())
      .filter(Boolean);
    const scoreLine = rest[0];
    if (scoreLine === undefined || !SCORE_LINE.test(scoreLine)) return null;
    const score = parseNumber(scoreLine);
    const k = SCORING.krillion;
    if (score === null || score > k.maxScore) return null;

    // The first line after the score that has emoji is the prompt row (may be absent).
    const row = rest.slice(1).find((l) => EMOJI.test(l));
    const prompts = row
      ? Array.from(segmenter.segment(row), (s) => s.segment).filter((g) => EMOJI.test(g))
      : [];
    const missedPrompts = prompts.filter((p) => p === MISSED).length;

    return {
      puzzleNumber,
      puzzleDate: null,
      puzzleKey: String(puzzleNumber),
      rawScore: { score, maxScore: k.maxScore, prompts, missedPrompts },
      normalizedScore: clamp(Math.min(score / k.topTierScore, 1) * 100),
      summary: `${score} pts`,
    };
  },
};
