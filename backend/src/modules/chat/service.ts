import { and, count, desc, eq, gte, isNull, lt, min } from 'drizzle-orm';
import { z } from 'zod';
import { isGameId } from '../../config/games.js';
import type { AppContext } from '../../context.js';
import { chatMessages, groupGames, groupMembers, users } from '../../db/schema.js';
import { AppError, forbidden, notFound } from '../../lib/errors.js';
import { chatDayStartFor, hasCompletedToday } from './unlock.js';

/** Max characters in one message (after trimming). */
export const MAX_MESSAGE_LENGTH = 500;
/** Per-user posting limit, counted in the DB so it holds across instances. */
export const CHAT_RATE_LIMIT = { max: 5, windowMs: 10_000 };

export interface ChatMessageDto {
  id: string;
  gameId: string;
  scope: 'group' | 'global';
  groupId: string | null;
  userId: string;
  displayName: string;
  text: string;
  createdAt: string;
}

export interface ChatPage {
  messages: ChatMessageDto[];
  nextBefore: string | null;
}

/** Identifies a room; used by REST query/params and by WebSocket subscribe frames. */
export const roomSchema = z
  .object({
    gameId: z.string().min(1).max(64),
    scope: z.enum(['group', 'global']),
    groupId: z.uuid().optional(),
  })
  .superRefine((r, ctx) => {
    if (r.scope === 'group' && !r.groupId) {
      ctx.addIssue({ code: 'custom', path: ['groupId'], message: 'groupId is required for group scope' });
    }
    if (r.scope === 'global' && r.groupId) {
      ctx.addIssue({ code: 'custom', path: ['groupId'], message: 'groupId must be omitted for global scope' });
    }
  });

export type RoomInput = z.infer<typeof roomSchema>;

export const listQuerySchema = z.object({
  before: z.string().regex(/^\d{1,18}$/, 'before must be a cursor from nextBefore').optional(),
  limit: z.coerce.number().int().min(1).max(100).default(50),
});

export const postBodySchema = z.object({
  text: z
    .string()
    .trim()
    .min(1, 'text must not be blank')
    .max(MAX_MESSAGE_LENGTH, `text must be at most ${MAX_MESSAGE_LENGTH} characters`),
});

export const chatLocked = () =>
  new AppError(403, 'CHAT_LOCKED', 'Finish this game today to unlock its chat');

/**
 * Checks the caller may use this room, in order: game exists (404), group membership (403),
 * group plays the game (404), caller finished the game today (403 CHAT_LOCKED).
 */
export async function authorizeRoom(ctx: AppContext, userId: string, room: RoomInput): Promise<void> {
  if (!isGameId(room.gameId)) throw notFound('Unknown game');

  if (room.scope === 'group') {
    const groupId = room.groupId!;
    const [member] = await ctx.db
      .select({ n: count() })
      .from(groupMembers)
      .where(and(eq(groupMembers.groupId, groupId), eq(groupMembers.userId, userId)));
    // Same answer for "no such group" and "not your group", so group ids don't leak.
    if (!member || member.n === 0) throw forbidden('You are not a member of this group');

    const [plays] = await ctx.db
      .select({ n: count() })
      .from(groupGames)
      .where(and(eq(groupGames.groupId, groupId), eq(groupGames.gameId, room.gameId)));
    if (!plays || plays.n === 0) throw notFound('This group does not play that game');
  }

  if (!(await hasCompletedToday(ctx, userId, room.gameId))) throw chatLocked();
}

const roomFilter = (room: RoomInput) =>
  and(
    eq(chatMessages.gameId, room.gameId),
    eq(chatMessages.scope, room.scope === 'group' ? 'GROUP' : 'GLOBAL'),
    room.scope === 'group' ? eq(chatMessages.groupId, room.groupId!) : isNull(chatMessages.groupId),
  );

/** Today's messages for a room, newest first. `before` is the id of the oldest message already seen. */
export async function listMessages(
  ctx: AppContext,
  userId: string,
  room: RoomInput,
  opts: { before?: string; limit: number },
): Promise<ChatPage> {
  await authorizeRoom(ctx, userId, room);
  const rows = await ctx.db
    .select({ m: chatMessages, displayName: users.displayName })
    .from(chatMessages)
    .innerJoin(users, eq(users.id, chatMessages.userId))
    .where(
      and(
        roomFilter(room),
        gte(chatMessages.createdAt, await chatDayStartFor(ctx, userId, room.gameId)),
        opts.before ? lt(chatMessages.id, Number(opts.before)) : undefined,
      ),
    )
    .orderBy(desc(chatMessages.id))
    .limit(opts.limit + 1);

  const page = rows.slice(0, opts.limit);
  return {
    messages: page.map((r) => toDto(r.m, r.displayName)),
    nextBefore: rows.length > opts.limit ? String(page[page.length - 1]!.m.id) : null,
  };
}

/** Stores a message after the same checks as reading. The caller publishes it to the hub. */
export async function createMessage(
  ctx: AppContext,
  user: { id: string; displayName: string },
  room: RoomInput,
  text: string,
): Promise<ChatMessageDto> {
  await authorizeRoom(ctx, user.id, room);
  await enforceRateLimit(ctx, user.id);

  const [row] = await ctx.db
    .insert(chatMessages)
    .values({
      gameId: room.gameId,
      scope: room.scope === 'group' ? 'GROUP' : 'GLOBAL',
      groupId: room.scope === 'group' ? room.groupId! : null,
      userId: user.id,
      text,
      createdAt: ctx.now(),
    })
    .returning();
  return toDto(row!, user.displayName);
}

async function enforceRateLimit(ctx: AppContext, userId: string): Promise<void> {
  const now = ctx.now();
  const windowStart = new Date(now.getTime() - CHAT_RATE_LIMIT.windowMs);
  const [recent] = await ctx.db
    .select({ n: count(), oldest: min(chatMessages.createdAt) })
    .from(chatMessages)
    .where(and(eq(chatMessages.userId, userId), gte(chatMessages.createdAt, windowStart)));
  if (recent && recent.n >= CHAT_RATE_LIMIT.max) {
    const retryAt = (recent.oldest?.getTime() ?? now.getTime()) + CHAT_RATE_LIMIT.windowMs;
    const retryAfter = Math.max(1, Math.ceil((retryAt - now.getTime()) / 1000));
    throw new AppError(429, 'RATE_LIMITED', 'You are sending messages too fast', {
      'retry-after': String(retryAfter),
    });
  }
}

function toDto(row: typeof chatMessages.$inferSelect, displayName: string): ChatMessageDto {
  return {
    id: String(row.id),
    gameId: row.gameId,
    scope: row.scope === 'GROUP' ? 'group' : 'global',
    groupId: row.groupId,
    userId: row.userId,
    displayName,
    text: row.text,
    createdAt: row.createdAt.toISOString(),
  };
}

