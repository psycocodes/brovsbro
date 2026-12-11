import { and, eq, gte, inArray, sql } from 'drizzle-orm';
import { CLANS } from '../../config/scoring.js';
import { gameOrder } from '../../config/games.js';
import type { AppContext } from '../../context.js';
import type { Db } from '../../db/client.js';
import { groupGames, groupMembers, groups, results, users } from '../../db/schema.js';
import { notFound } from '../../lib/errors.js';
import { addDays, startOfUtcDay, utcDate } from '../../lib/time.js';
import { todayFor } from '../results/service.js';
import { bonusKey, computeGroupBonuses, isBonusActive } from '../scoring/groupBonus.js';
import { computeStreak, loadStreaks } from '../scoring/streaks.js';

export type Period = 'day' | 'week' | 'all';

/**
 * Board windows are UTC calendar days, for global and group boards alike, and filter on when the
 * result was submitted (`results.submitted_at`): `day` = since 00:00 UTC today, `week` = the last
 * 7 UTC days including today, `all` = everything.
 */
export function periodStart(period: Period, now: Date): Date | null {
  if (period === 'all') return null;
  const today = startOfUtcDay(now);
  return period === 'day' ? today : new Date(today.getTime() - 6 * 86_400_000);
}

export interface PlayerLeaderboardEntry {
  rank: number;
  userId: string;
  displayName: string;
  points: number;
  streakDays: number;
}
export interface PlayerLeaderboard {
  period: Period;
  entries: PlayerLeaderboardEntry[];
  me: PlayerLeaderboardEntry | null;
}
export interface ClanLeaderboardEntry {
  rank: number;
  groupId: string;
  name: string;
  memberCount: number;
  points: number;
  streakDays: number;
  /** The caller is a current member of this clan. */
  isMine: boolean;
}
export interface ClanLeaderboard {
  period: Period;
  entries: ClanLeaderboardEntry[];
  /** The caller's best-ranked clan with its real rank, even outside the page; null if they are in none. */
  me: ClanLeaderboardEntry | null;
}
export interface GroupTodayEntry {
  gameId: string;
  done: boolean;
  membersDone: number;
  membersTotal: number;
  /** Whether the group bonus is currently active for this game (rule lives in config). */
  bonusActive: boolean;
}

/** Standard competition ranking over entries already sorted by points desc: ties share a rank. */
function withRanks<T extends { points: number }>(sorted: T[]): (T & { rank: number })[] {
  let rank = 0;
  return sorted.map((e, i) => {
    if (i === 0 || e.points !== sorted[i - 1]!.points) rank = i + 1;
    return { ...e, rank };
  });
}

const byPointsThenName = (a: { points: number; name: string; id: string }, b: typeof a) =>
  b.points - a.points || a.name.localeCompare(b.name) || a.id.localeCompare(b.id);

// ---- Global players ---------------------------------------------------------------------------

/**
 * Players ranked by base points (no group bonus) over the period. Only players with points in the
 * window appear; `me` is the caller's row wherever it falls, or null if they have no points.
 * (Aggregates every scoring user in memory; fine for v1, push into SQL with rank() if it grows.)
 */
export async function getPlayerLeaderboard(
  ctx: AppContext,
  callerId: string,
  period: Period,
  limit: number,
  offset: number,
): Promise<PlayerLeaderboard> {
  const start = periodStart(period, ctx.now());
  const total = sql<number>`sum(${results.points})::int`;
  const rows = await ctx.db
    .select({ userId: results.userId, displayName: users.displayName, points: total })
    .from(results)
    .innerJoin(users, eq(users.id, results.userId))
    .where(start ? gte(results.submittedAt, start) : undefined)
    .groupBy(results.userId, users.displayName)
    .having(sql`sum(${results.points}) > 0`);

  const sorted = rows.sort((a, b) =>
    byPointsThenName({ points: a.points, name: a.displayName, id: a.userId }, { points: b.points, name: b.displayName, id: b.userId }),
  );
  const ranked = withRanks(sorted);
  const page = ranked.slice(offset, offset + limit);
  const me = ranked.find((r) => r.userId === callerId);

  const streaks = await loadStreaks(ctx.db, [...new Set([...page.map((r) => r.userId), ...(me ? [me.userId] : [])])], ctx.now());
  const toEntry = (r: (typeof ranked)[number]): PlayerLeaderboardEntry => ({
    rank: r.rank,
    userId: r.userId,
    displayName: r.displayName,
    points: r.points,
    streakDays: streaks.get(r.userId) ?? 0,
  });
  return { period, entries: page.map(toEntry), me: me ? toEntry(me) : null };
}

// ---- Group-scoped scoring (group board + clans) -----------------------------------------------

interface GroupScore {
  groupId: string;
  name: string;
  members: { userId: string; displayName: string }[];
  /** Base + group-bonus points per member within the period (members with none are present at 0). */
  points: Map<string, number>;
  /** Game-days (all time) -> distinct members with a result, for the clan streak. */
  presence: Map<string, Set<string>>;
}

/**
 * Scores groups in group scope: only the group's chosen games and current members count, and the
 * group bonus (modules/scoring/groupBonus.ts) is added. Bonus qualification looks at all of a
 * group's results (so a game-day straddling the period start is judged whole); only results
 * submitted inside the period are summed.
 */
async function scoreGroups(db: Db, groupIds: string[], period: Period, now: Date): Promise<GroupScore[]> {
  if (groupIds.length === 0) return [];
  const start = periodStart(period, now);
  const [groupRows, memberRows, gameRows] = await Promise.all([
    db.select({ id: groups.id, name: groups.name }).from(groups).where(inArray(groups.id, groupIds)),
    db
      .select({ groupId: groupMembers.groupId, userId: users.id, displayName: users.displayName })
      .from(groupMembers)
      .innerJoin(users, eq(users.id, groupMembers.userId))
      .where(inArray(groupMembers.groupId, groupIds)),
    db.select().from(groupGames).where(inArray(groupGames.groupId, groupIds)),
  ]);

  const allUsers = [...new Set(memberRows.map((m) => m.userId))];
  const allGames = [...new Set(gameRows.map((g) => g.gameId))];
  const resultRows =
    allUsers.length && allGames.length
      ? await db
          .select({
            userId: results.userId,
            gameId: results.gameId,
            gameDay: results.gameDay,
            points: results.points,
            submittedAt: results.submittedAt,
          })
          .from(results)
          .where(and(inArray(results.userId, allUsers), inArray(results.gameId, allGames)))
      : [];

  return groupRows.map((g) => {
    const members = memberRows.filter((m) => m.groupId === g.id);
    const memberIds = new Set(members.map((m) => m.userId));
    const games = new Set(gameRows.filter((r) => r.groupId === g.id).map((r) => r.gameId));
    const own = resultRows.filter((r) => memberIds.has(r.userId) && games.has(r.gameId));
    const bonuses = computeGroupBonuses(members.length, own);

    const points = new Map(members.map((m) => [m.userId, 0]));
    const presence = new Map<string, Set<string>>();
    for (const r of own) {
      const set = presence.get(r.gameDay) ?? new Set<string>();
      set.add(r.userId);
      presence.set(r.gameDay, set);
      if (start && r.submittedAt < start) continue;
      points.set(r.userId, (points.get(r.userId) ?? 0) + r.points + (bonuses.get(bonusKey(r)) ?? 0));
    }
    return { groupId: g.id, name: g.name, members, points, presence };
  });
}

async function requireMember(db: Db, groupId: string, userId: string): Promise<void> {
  const [row] = await db
    .select({ n: sql<number>`count(*)::int` })
    .from(groupMembers)
    .where(and(eq(groupMembers.groupId, groupId), eq(groupMembers.userId, userId)));
  if (!row || row.n === 0) throw notFound('Group not found');
}

/** Every member of the group ranked by points in group scope (bonus included), zeros included. */
export async function getGroupLeaderboard(
  ctx: AppContext,
  callerId: string,
  groupId: string,
  period: Period,
): Promise<PlayerLeaderboard> {
  await requireMember(ctx.db, groupId, callerId);
  const [score] = await scoreGroups(ctx.db, [groupId], period, ctx.now());
  if (!score) throw notFound('Group not found');
  const sorted = score.members
    .map((m) => ({ userId: m.userId, displayName: m.displayName, points: score.points.get(m.userId) ?? 0 }))
    .sort((a, b) => byPointsThenName({ points: a.points, name: a.displayName, id: a.userId }, { points: b.points, name: b.displayName, id: b.userId }));
  const streaks = await loadStreaks(ctx.db, sorted.map((s) => s.userId), ctx.now());
  const entries = withRanks(sorted).map((r) => ({
    rank: r.rank,
    userId: r.userId,
    displayName: r.displayName,
    points: r.points,
    streakDays: streaks.get(r.userId) ?? 0,
  }));
  return { period, entries, me: entries.find((e) => e.userId === callerId) ?? null };
}

// ---- Clans ------------------------------------------------------------------------------------

/**
 * Clans (groups with is_clan) ranked by CLANS.aggregate over the members' group-scope points
 * (default: the sum, group bonus included). Streak = consecutive game-days on which at least
 * CLANS.streakMemberFraction of members played any of the clan's games. Each entry says whether
 * the caller belongs to it (`isMine`), and `me` is the caller's best-ranked clan wherever it falls.
 */
export async function getClanLeaderboard(
  ctx: AppContext,
  callerId: string,
  period: Period,
  limit: number,
  offset: number,
): Promise<ClanLeaderboard> {
  const now = ctx.now();
  const clanIds = (await ctx.db.select({ id: groups.id }).from(groups).where(eq(groups.isClan, true))).map((r) => r.id);
  const scores = await scoreGroups(ctx.db, clanIds, period, now);
  const today = utcDate(now);
  const mine = new Set(scores.filter((s) => s.members.some((m) => m.userId === callerId)).map((s) => s.groupId));

  const rows = scores
    .filter((s) => s.members.length > 0)
    .map((s) => {
      const sum = [...s.points.values()].reduce((a, b) => a + b, 0);
      const points = CLANS.aggregate === 'SUM' ? sum : Math.round(sum / s.members.length);
      const needed = Math.max(1, Math.ceil(CLANS.streakMemberFraction * s.members.length));
      const days = [...s.presence].filter(([, set]) => set.size >= needed).map(([d]) => d);
      return {
        groupId: s.groupId,
        name: s.name,
        memberCount: s.members.length,
        points,
        streakDays: computeStreak(days, today),
        isMine: mine.has(s.groupId),
      };
    })
    .sort((a, b) => byPointsThenName({ points: a.points, name: a.name, id: a.groupId }, { points: b.points, name: b.name, id: b.groupId }));

  const ranked = withRanks(rows);
  // `ranked` is sorted best first, so the first of the caller's clans is their best-ranked one.
  return { period, entries: ranked.slice(offset, offset + limit), me: ranked.find((r) => r.isMine) ?? null };
}

// ---- Group today ------------------------------------------------------------------------------

/** Per game the group plays: has the caller finished today's puzzle, and how many members have. */
export async function getGroupToday(ctx: AppContext, callerId: string, groupId: string): Promise<GroupTodayEntry[]> {
  await requireMember(ctx.db, groupId, callerId);
  const now = ctx.now();
  const [members, games] = await Promise.all([
    ctx.db
      .select({ userId: users.id, timezone: users.timezone })
      .from(groupMembers)
      .innerJoin(users, eq(users.id, groupMembers.userId))
      .where(eq(groupMembers.groupId, groupId)),
    ctx.db.select({ gameId: groupGames.gameId }).from(groupGames).where(eq(groupGames.groupId, groupId)),
  ]);
  const gameIds = games.map((g) => g.gameId);
  if (gameIds.length === 0 || members.length === 0) return [];

  const rows = await ctx.db
    .select({ userId: results.userId, gameId: results.gameId, gameDay: results.gameDay })
    .from(results)
    .where(
      and(
        inArray(results.userId, members.map((m) => m.userId)),
        inArray(results.gameId, gameIds),
        gte(results.gameDay, addDays(utcDate(now), -2)),
      ),
    );

  return gameIds
    .sort((a, b) => gameOrder(a) - gameOrder(b))
    .map((gameId) => {
      const doneIds = new Set<string>();
      for (const m of members) {
        const today = todayFor(gameId, now, m.timezone);
        if (rows.some((r) => r.userId === m.userId && r.gameId === gameId && r.gameDay >= today)) doneIds.add(m.userId);
      }
      return {
        gameId,
        done: doneIds.has(callerId),
        membersDone: doneIds.size,
        membersTotal: members.length,
        bonusActive: isBonusActive(doneIds.size, members.length),
      };
    });
}
