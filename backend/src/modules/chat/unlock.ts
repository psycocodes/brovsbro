import { eq } from 'drizzle-orm';
import { getGame } from '../../config/games.js';
import type { AppContext } from '../../context.js';
import { users } from '../../db/schema.js';
import { gameDayFor, gameDayStart, startOfUtcDay } from '../../lib/time.js';
import { hasResultFor, todayFor } from '../results/service.js';

/**
 * The single source of truth for chat unlock is the results module: a user has "completed today"
 * when they have a recorded result counting for the game's current game-day (reset rule applied
 * in the user's profile timezone). Whether unparseable text and MANUAL results count follows
 * `UNPARSEABLE_COUNTS_AS_DONE` in config/scoring.ts (see hasResultFor), the same flag that
 * decides `chatUnlocked` on POST /results.
 */

async function profileTimezone(ctx: AppContext, userId: string): Promise<string | null> {
  const [row] = await ctx.db.select({ tz: users.timezone }).from(users).where(eq(users.id, userId));
  return row?.tz ?? null;
}

/**
 * When the current game-day of `gameId` began for a player in `tz`: chat history is cut here, so a
 * room rolls over with the game (local midnight, or the fixed UTC reset time).
 */
export function chatDayStart(now: Date, gameId: string, tz: string | null): Date {
  const game = getGame(gameId);
  if (!game) return startOfUtcDay(now);
  return gameDayStart(game.resetRule, gameDayFor(game.resetRule, now, tz), tz);
}

/** `chatDayStart` for a user, using their profile timezone. */
export async function chatDayStartFor(ctx: AppContext, userId: string, gameId: string): Promise<Date> {
  return chatDayStart(ctx.now(), gameId, await profileTimezone(ctx, userId));
}

/** The chat unlock rule: has `userId` finished `gameId` for the current game-day? */
export async function hasCompletedToday(ctx: AppContext, userId: string, gameId: string): Promise<boolean> {
  const today = todayFor(gameId, ctx.now(), await profileTimezone(ctx, userId));
  return hasResultFor(ctx.db, userId, gameId, today);
}
