import { and, eq, inArray } from 'drizzle-orm';
import { UNPARSEABLE_COUNTS_AS_DONE } from '../../config/scoring.js';
import type { Db } from '../../db/client.js';
import { results, users } from '../../db/schema.js';
import { addDays, localDate } from '../../lib/time.js';

/**
 * Streak rule: the number of consecutive game-days (calendar date labels, see results.game_day)
 * ending at the player's current day, each having at least one accepted result for any game.
 *
 * - The streak is still alive if the player has not played yet today but played yesterday, so it
 *   does not read 0 every morning. It is 0 once a whole day (before yesterday) is missed.
 * - A result dated one day ahead of the player's today (timezone skew, or a UTC_AT game that has
 *   already rolled over) counts and anchors the streak.
 * - Accepted includes unparseable/MANUAL results while UNPARSEABLE_COUNTS_AS_DONE is on.
 *
 * Computed on read from the results table (a distinct-days query per user). If this ever gets hot,
 * materialise it into a per-user table keyed on (user, game_day); the function below stays the
 * single definition.
 */
export function computeStreak(days: Iterable<string>, today: string): number {
  const set = new Set(days);
  let cursor = set.has(addDays(today, 1)) ? addDays(today, 1) : set.has(today) ? today : addDays(today, -1);
  let n = 0;
  while (set.has(cursor)) {
    n++;
    cursor = addDays(cursor, -1);
  }
  return n;
}

/** Streaks for several users at once, each measured against the user's own local "today". */
export async function loadStreaks(db: Db, userIds: string[], now: Date): Promise<Map<string, number>> {
  const out = new Map<string, number>();
  if (userIds.length === 0) return out;
  const [tzRows, dayRows] = await Promise.all([
    db.select({ id: users.id, timezone: users.timezone }).from(users).where(inArray(users.id, userIds)),
    db
      .selectDistinct({ userId: results.userId, gameDay: results.gameDay })
      .from(results)
      .where(
        and(
          inArray(results.userId, userIds),
          UNPARSEABLE_COUNTS_AS_DONE ? undefined : eq(results.parseStatus, 'PARSED'),
        ),
      ),
  ]);
  const days = new Map<string, string[]>();
  for (const r of dayRows) days.set(r.userId, [...(days.get(r.userId) ?? []), r.gameDay]);
  for (const u of tzRows) out.set(u.id, computeStreak(days.get(u.id) ?? [], localDate(now, u.timezone)));
  return out;
}
