import { asc, count, eq, inArray, and, ne } from 'drizzle-orm';
import { gameOrder, isGameId } from '../../config/games.js';
import type { AppContext } from '../../context.js';
import type { Db } from '../../db/client.js';
import { groupGames, groupMembers, groups, users } from '../../db/schema.js';
import { completedGamesToday } from '../results/service.js';
import { generateInviteCode, normalizeInviteCode } from '../../lib/crypto.js';
import { badRequest, forbidden, notFound } from '../../lib/errors.js';

export interface GroupSummary {
  id: string;
  name: string;
  memberCount: number;
  gameIds: string[];
  isClan: boolean;
}

export interface GroupMember {
  userId: string;
  displayName: string;
  isCreator: boolean;
  joinedAt: string;
  /** How many of the group's games this member has finished on their own current game-day. */
  doneToday: number;
}

export interface Group extends GroupSummary {
  inviteCode: string;
  createdBy: string;
  createdAt: string;
  members: GroupMember[];
}

type Tx = Parameters<Parameters<Db['transaction']>[0]>[0];

/** Rejects unknown ids and duplicates; returns ids in catalog order. */
export function validateGameIds(gameIds: string[]): string[] {
  const unknown = gameIds.filter((id) => !isGameId(id));
  if (unknown.length) throw badRequest(`Unknown gameIds: ${unknown.join(', ')}`);
  return [...new Set(gameIds)].sort((a, b) => gameOrder(a) - gameOrder(b));
}

/** Summaries for the given group ids, preserving input order. */
async function loadSummaries(db: Db, groupIds: string[]): Promise<GroupSummary[]> {
  if (groupIds.length === 0) return [];
  const [rows, counts, gameRows] = await Promise.all([
    db.select().from(groups).where(inArray(groups.id, groupIds)),
    db
      .select({ groupId: groupMembers.groupId, n: count() })
      .from(groupMembers)
      .where(inArray(groupMembers.groupId, groupIds))
      .groupBy(groupMembers.groupId),
    db.select().from(groupGames).where(inArray(groupGames.groupId, groupIds)),
  ]);
  const memberCount = new Map(counts.map((c) => [c.groupId, c.n]));
  const games = new Map<string, string[]>();
  for (const g of gameRows) games.set(g.groupId, [...(games.get(g.groupId) ?? []), g.gameId]);
  const byId = new Map(rows.map((r) => [r.id, r]));

  return groupIds.flatMap((id) => {
    const row = byId.get(id);
    if (!row) return [];
    return [
      {
        id,
        name: row.name,
        memberCount: memberCount.get(id) ?? 0,
        gameIds: (games.get(id) ?? []).sort((a, b) => gameOrder(a) - gameOrder(b)),
        isClan: row.isClan,
      },
    ];
  });
}

async function loadDetail(ctx: AppContext, groupId: string): Promise<Group> {
  const db = ctx.db;
  const [[summary], [row], memberRows] = await Promise.all([
    loadSummaries(db, [groupId]),
    db.select().from(groups).where(eq(groups.id, groupId)),
    db
      .select({
        userId: users.id,
        displayName: users.displayName,
        timezone: users.timezone,
        joinedAt: groupMembers.joinedAt,
      })
      .from(groupMembers)
      .innerJoin(users, eq(users.id, groupMembers.userId))
      .where(eq(groupMembers.groupId, groupId))
      .orderBy(asc(groupMembers.joinedAt), asc(users.id)),
  ]);
  if (!summary || !row) throw notFound('Group not found');
  const done = await completedGamesToday(db, ctx.now(), memberRows, summary.gameIds);
  return {
    ...summary,
    inviteCode: row.inviteCode,
    createdBy: row.createdBy,
    createdAt: row.createdAt.toISOString(),
    members: memberRows.map((m) => ({
      userId: m.userId,
      displayName: m.displayName,
      isCreator: m.userId === row.createdBy,
      joinedAt: m.joinedAt.toISOString(),
      doneToday: done.get(m.userId)?.size ?? 0,
    })),
  };
}

async function isMember(db: Db, groupId: string, userId: string): Promise<boolean> {
  const [row] = await db
    .select({ n: count() })
    .from(groupMembers)
    .where(and(eq(groupMembers.groupId, groupId), eq(groupMembers.userId, userId)));
  return (row?.n ?? 0) > 0;
}

/** Non-members get 404 rather than 403 so group ids don't leak. */
async function requireMember(db: Db, groupId: string, userId: string): Promise<void> {
  if (!(await isMember(db, groupId, userId))) throw notFound('Group not found');
}

export async function createGroup(
  ctx: AppContext,
  userId: string,
  input: { name: string; gameIds: string[] },
): Promise<Group> {
  const gameIds = validateGameIds(input.gameIds);
  const groupId = await ctx.db.transaction(async (tx: Tx) => {
    // Invite codes are random; retry on the (very unlikely) unique collision.
    for (let attempt = 0; attempt < 5; attempt++) {
      const [row] = await tx
        .insert(groups)
        .values({
          name: input.name,
          inviteCode: generateInviteCode(),
          createdBy: userId,
          createdAt: ctx.now(),
        })
        .onConflictDoNothing({ target: groups.inviteCode })
        .returning({ id: groups.id });
      if (!row) continue;
      await tx.insert(groupMembers).values({ groupId: row.id, userId, joinedAt: ctx.now() });
      await tx.insert(groupGames).values(gameIds.map((gameId) => ({ groupId: row.id, gameId })));
      return row.id;
    }
    throw new Error('Could not allocate a unique invite code');
  });
  return loadDetail(ctx, groupId);
}

export async function joinGroup(ctx: AppContext, userId: string, rawCode: string): Promise<Group> {
  const [group] = await ctx.db
    .select({ id: groups.id })
    .from(groups)
    .where(eq(groups.inviteCode, normalizeInviteCode(rawCode)));
  if (!group) throw notFound('Invalid invite code');
  // Idempotent: joining a group you're already in just returns it.
  await ctx.db
    .insert(groupMembers)
    .values({ groupId: group.id, userId, joinedAt: ctx.now() })
    .onConflictDoNothing();
  return loadDetail(ctx, group.id);
}

export async function listMyGroups(ctx: AppContext, userId: string): Promise<GroupSummary[]> {
  const rows = await ctx.db
    .select({ id: groupMembers.groupId })
    .from(groupMembers)
    .innerJoin(groups, eq(groups.id, groupMembers.groupId))
    .where(eq(groupMembers.userId, userId))
    .orderBy(asc(groups.createdAt), asc(groups.id));
  return loadSummaries(ctx.db, rows.map((r) => r.id));
}

export async function getGroup(ctx: AppContext, userId: string, groupId: string): Promise<Group> {
  await requireMember(ctx.db, groupId, userId);
  return loadDetail(ctx, groupId);
}

export async function updateGroup(
  ctx: AppContext,
  userId: string,
  groupId: string,
  patch: { name?: string; isClan?: boolean; gameIds?: string[] },
): Promise<Group> {
  await requireMember(ctx.db, groupId, userId);
  const [group] = await ctx.db.select().from(groups).where(eq(groups.id, groupId));
  if (!group) throw notFound('Group not found');
  if (group.createdBy !== userId) throw forbidden('Only the group creator can change group settings');

  const gameIds = patch.gameIds ? validateGameIds(patch.gameIds) : undefined;
  await ctx.db.transaction(async (tx: Tx) => {
    const fields = {
      ...(patch.name !== undefined ? { name: patch.name } : {}),
      ...(patch.isClan !== undefined ? { isClan: patch.isClan } : {}),
    };
    if (Object.keys(fields).length) await tx.update(groups).set(fields).where(eq(groups.id, groupId));
    if (gameIds) {
      await tx.delete(groupGames).where(eq(groupGames.groupId, groupId));
      await tx.insert(groupGames).values(gameIds.map((gameId) => ({ groupId, gameId })));
    }
  });
  return loadDetail(ctx, groupId);
}

/**
 * Removes the caller from the group. The creator role passes to the earliest-joined remaining
 * member; the last member leaving deletes the group (games, members and chat rows cascade). The
 * leaver's results stay. Non-members get 404.
 */
export async function leaveGroup(ctx: AppContext, userId: string, groupId: string): Promise<void> {
  await ctx.db.transaction(async (tx: Tx) => {
    // Lock the group row so concurrent leaves serialise (last-member detection, hand-off).
    const [group] = await tx.select().from(groups).where(eq(groups.id, groupId)).for('update');
    if (!group) throw notFound('Group not found');
    const [mine] = await tx
      .select({ userId: groupMembers.userId })
      .from(groupMembers)
      .where(and(eq(groupMembers.groupId, groupId), eq(groupMembers.userId, userId)));
    if (!mine) throw notFound('Group not found');

    const [next] = await tx
      .select({ userId: groupMembers.userId })
      .from(groupMembers)
      .where(and(eq(groupMembers.groupId, groupId), ne(groupMembers.userId, userId)))
      .orderBy(asc(groupMembers.joinedAt), asc(groupMembers.userId))
      .limit(1);
    if (!next) {
      await tx.delete(groups).where(eq(groups.id, groupId));
      return;
    }
    await tx.delete(groupMembers).where(and(eq(groupMembers.groupId, groupId), eq(groupMembers.userId, userId)));
    if (group.createdBy === userId) {
      await tx.update(groups).set({ createdBy: next.userId }).where(eq(groups.id, groupId));
    }
  });
}
