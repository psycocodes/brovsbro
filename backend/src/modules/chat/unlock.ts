import { and, eq, gte, inArray, sql } from 'drizzle-orm';
import type { AppContext } from '../../context.js';
import { results } from '../../db/schema.js';

/**
 * Result parse statuses that count as "finished the game". UNPARSEABLE results are stored raw
 * but do not unlock chat (open policy question in backend/README.md; change it here).
 */
const UNLOCKING_STATUSES = ['PARSED', 'MANUAL'] as const;

/**
 * TODO(results): replace with the results module's game-day helper. The real "today" follows
 * the game's reset rule (LOCAL_MIDNIGHT in the user's timezone, or UTC_AT), and a result belongs
 * to the puzzle it was submitted for. Until then "today" is simply the current UTC day.
 */
export function chatDayStart(now: Date): Date {
  return new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth(), now.getUTCDate()));
}

/**
 * The chat unlock rule: has `userId` got an accepted result for `gameId` for the current game-day?
 * Chat history is bounded by the same window (see `chatDayStart`), so a room "rolls over" with it.
 */
export async function hasCompletedToday(ctx: AppContext, userId: string, gameId: string): Promise<boolean> {
  const since = chatDayStart(ctx.now());
  const [row] = await ctx.db
    .select({ one: sql<number>`1` })
    .from(results)
    .where(
      and(
        eq(results.userId, userId),
        eq(results.gameId, gameId),
        inArray(results.parseStatus, [...UNLOCKING_STATUSES]),
        gte(results.submittedAt, since),
      ),
    )
    .limit(1);
  return row !== undefined;
}
