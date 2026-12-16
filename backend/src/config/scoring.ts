/**
 * Scoring, streak and group-bonus configuration. Next to the per-game `weight` in games.ts.
 * Everything here is server-side only and never serialized to clients. Kai: tune freely.
 *
 * points(result) = round(normalizedScore (0..100) * game.weight)
 * Streaks are display-only for now (no points); the group bonus is applied only in
 * group-scoped boards (see modules/scoring/groupBonus.ts).
 */

// ---- Normalisation curves (raw result -> 0..100) -----------------------------------------------

/** Score by number of guesses (index 0 = solved in 1) for X/6 style games; `fail` is for X/6. */
export interface GuessTable {
  byGuess: readonly number[];
  fail: number;
}

/** Piecewise-linear time curve: [seconds, score] points, ascending. Faster than the first point
 * gets the first score; slower than the last gets `floor`. */
export interface TimeCurve {
  points: readonly (readonly [seconds: number, score: number])[];
  floor: number;
}

export const SCORING = {
  wordle: { byGuess: [100, 85, 70, 55, 40, 25], fail: 5 } satisfies GuessTable,
  worldle: { byGuess: [100, 85, 70, 55, 40, 25], fail: 5 } satisfies GuessTable,
  connections: {
    /** Score by mistakes made when all four groups were solved (0..3 mistakes). */
    byMistakes: [100, 80, 60, 40],
    /** Ran out of mistakes before solving all groups. */
    fail: 10,
  },
  globle: {
    /** Unlimited guesses: 100 for 1 guess, minus `perExtraGuess` for each extra, never below `floor`. */
    perExtraGuess: 5,
    floor: 20,
  },
  /** NYT Mini: typical solves are 30-90 s. */
  nytMini: {
    points: [
      [15, 100],
      [30, 90],
      [60, 70],
      [120, 40],
      [300, 15],
    ],
    floor: 10,
  } satisfies TimeCurve,
  /** NYT Crossword: weekday difficulty differs; one curve for now (open question for Kai). */
  nytCrossword: {
    points: [
      [300, 100],
      [600, 90],
      [1200, 75],
      [1800, 55],
      [3600, 30],
      [7200, 15],
    ],
    floor: 10,
  } satisfies TimeCurve,
  /**
   * Krillion, from the game's own results screen (read 2026-12-16): tiers are 0-150 Plankton,
   * 151-250 Schooler, 251-350 Rare, 351-449 Deep cut, 450+ "One in a krillion" (top tier).
   * normalized = min(score / topTierScore, 1) * 100, so the top tier is full marks.
   * `maxScore` is only a plausibility limit: 7 prompts, each worth at most 100 per third-party
   * guides, so a score above 700 is rejected as unparseable. Revisit if a real share exceeds it.
   */
  krillion: { promptCount: 7, maxPerPrompt: 100, maxScore: 7 * 100, topTierScore: 450 },
  /** Games with no known share format: participation credit only. */
  genericParticipation: 50,
} as const;

// ---- Puzzle numbering / validation -------------------------------------------------------------

/**
 * For numbered puzzles: the calendar date of puzzle number `firstNumber` (the day the puzzle goes
 * live for LOCAL_MIDNIGHT games). Number N is on `epoch + (N - firstNumber)` days.
 *
 * - wordle: #0 = 2021-06-19 (verified: #1000 = 2024-03-15).
 * - connections: #1 = 2023-06-12 (verified against dated puzzles: #912 = 2025-12-09, #1048 = 2026-04-24).
 * - krillion: #1 = 2026-07-16 (one puzzle number only: #154 shared on 2026-12-16 in Asia/Kolkata; fits the
 *   July 2026 launch, but nothing else confirms it, so re-check when a second share is seen).
 * - worldle: #0 = 2022-01-21 (cross-checked only from a third-party page listing #1775 = 2026-12-01;
 *   not confirmed from the game itself).
 */
export const PUZZLE_EPOCHS: Readonly<Record<string, { epoch: string; firstNumber: number }>> = {
  wordle: { epoch: '2021-06-19', firstNumber: 0 },
  connections: { epoch: '2023-06-12', firstNumber: 1 },
  worldle: { epoch: '2022-01-21', firstNumber: 0 },
  krillion: { epoch: '2026-07-16', firstNumber: 1 },
};

/** A puzzle dated within this many days of the player's game-day is accepted (timezone skew). */
export const PUZZLE_DAY_TOLERANCE = 1;

// ---- Policy flags ------------------------------------------------------------------------------

/**
 * Friend-trust default (needs Kai's sign-off): text we cannot parse, and `MANUAL` submissions, are
 * stored and flagged, score 0, but still count as "done" (unlock chat, count for streaks).
 * Set false to reject them instead (response `accepted: false, reason: UNPARSEABLE`, nothing stored).
 */
export const UNPARSEABLE_COUNTS_AS_DONE = true;

// ---- Group bonus -------------------------------------------------------------------------------

/**
 * DEFAULT RULE (Kai's call to change): for each (game, game-day), if at least `minFraction` of a
 * group's members (and the group has at least `minMembers` members) have an accepted result, every
 * member with an accepted result for it gets `bonusPercent` % extra points on that result, in
 * group-scoped boards only (group leaderboard, clan board). Isolated in modules/scoring/groupBonus.ts.
 */
export const GROUP_BONUS = {
  minMembers: 3,
  minFraction: 0.75,
  bonusPercent: 25,
} as const;

// ---- Clans -------------------------------------------------------------------------------------

export const CLANS = {
  /** SUM favours big groups; AVERAGE_PER_MEMBER divides by member count. */
  aggregate: 'SUM' as 'SUM' | 'AVERAGE_PER_MEMBER',
  /** A clan "streak" day is a game-day on which at least this fraction of members (min 1) played. */
  streakMemberFraction: 0.5,
};
