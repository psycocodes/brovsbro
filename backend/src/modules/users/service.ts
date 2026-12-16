import { eq, sql } from 'drizzle-orm';
import { z } from 'zod';
import type { AppContext } from '../../context.js';
import { results, users } from '../../db/schema.js';
import { notFound } from '../../lib/errors.js';
import { loadStreaks } from '../scoring/streaks.js';

export interface UserProfile {
  id: string;
  email: string;
  displayName: string;
  timezone: string | null;
  streakDays: number;
  totalPoints: number;
}

type UserRow = typeof users.$inferSelect;

/**
 * Builds the public profile. totalPoints is summed from results (base points, no group bonus);
 * streakDays comes from the streak engine (modules/scoring/streaks.ts).
 */
export async function toProfile(ctx: AppContext, user: UserRow): Promise<UserProfile> {
  const [{ total }] = (await ctx.db
    .select({ total: sql<number>`coalesce(sum(${results.points}), 0)::int` })
    .from(results)
    .where(eq(results.userId, user.id))) as [{ total: number }];
  return {
    id: user.id,
    email: user.email,
    displayName: user.displayName,
    timezone: user.timezone,
    streakDays: (await loadStreaks(ctx.db, [user.id], ctx.now())).get(user.id) ?? 0,
    totalPoints: total,
  };
}

export async function updateProfile(
  ctx: AppContext,
  userId: string,
  patch: { displayName?: string; timezone?: string },
): Promise<UserRow> {
  const [row] = await ctx.db
    .update(users)
    .set(patch)
    .where(eq(users.id, userId))
    .returning();
  if (!row) throw notFound('User not found');
  return row;
}

/** The display-name rules shared by PATCH /me and sign-in: trimmed, 1 to 40 characters. */
export const displayNameSchema = z.string().trim().min(1).max(40);

/** A trimmed name if it passes the display-name rules, else null (e.g. a provider's 80-char name). */
export function validDisplayName(candidate: string | null | undefined): string | null {
  const r = displayNameSchema.safeParse(candidate);
  return r.success ? r.data : null;
}

/** Default display name: the local part of the email, capped. */
export function defaultDisplayName(email: string): string {
  return (email.split('@')[0] ?? 'player').slice(0, 40) || 'player';
}
