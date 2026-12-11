import { and, desc, eq, gte, inArray } from 'drizzle-orm';
import { UNPARSEABLE_COUNTS_AS_DONE } from '../../config/scoring.js';
import { gameOrder, getGame } from '../../config/games.js';
import type { AppContext } from '../../context.js';
import type { Db } from '../../db/client.js';
import { results, users } from '../../db/schema.js';
import { badRequest } from '../../lib/errors.js';
import { addDays, gameDayFor, isTimeZone, utcDate } from '../../lib/time.js';
import { parseShare, type ParsedShare } from './parsers/index.js';
import { resolvePuzzle } from './puzzle.js';

export type ResultSourceValue = 'WEB_SHARE' | 'CLIPBOARD' | 'MANUAL' | 'PASTE' | 'SHARE_INTENT';
export type RejectReason = 'UNPARSEABLE' | 'WRONG_GAME' | 'WRONG_PUZZLE';

export interface ResultScore {
  points: number;
  summary: string;
  detail: Record<string, unknown>;
}

export interface SubmitResultResponse {
  /** True when the result is recorded (new or a repeat of an earlier one); false when rejected. */
  accepted: boolean;
  /** True when this exact puzzle had already been submitted; `score` is then the original. */
  duplicate: boolean;
  puzzleId: string | null;
  score: ResultScore | null;
  chatUnlocked: boolean;
  /** `UNPARSEABLE` also accompanies `accepted: true` when friend-trust mode stored unscored text. */
  reason: RejectReason | null;
}

export interface TodayResult {
  gameId: string;
  puzzleId: string;
  score: ResultScore | null;
  submittedAt: string;
}

type UserRow = typeof users.$inferSelect;
type ResultRow = typeof results.$inferSelect;
type Tx = Parameters<Parameters<Db['transaction']>[0]>[0];

export interface SubmitInput {
  gameId: string;
  text: string;
  source: ResultSourceValue;
  /** Device clock, epoch ms. Informational. */
  capturedAt: number;
  timezone?: string | undefined;
}

/** Stored in results.score_detail. */
interface StoredDetail {
  summary: string;
  raw: Record<string, unknown>;
}

function toScore(row: ResultRow): ResultScore | null {
  if (row.parseStatus === 'MANUAL') return null;
  const d = (row.scoreDetail ?? { summary: 'Unscored', raw: {} }) as StoredDetail;
  return { points: row.points, summary: d.summary, detail: d.raw };
}

function reasonFor(row: ResultRow): RejectReason | null {
  return row.parseStatus === 'UNPARSEABLE' ? 'UNPARSEABLE' : null;
}

/**
 * The timezone to decide "today" in for a request that may carry one. A valid IANA zone that
 * differs from the stored profile timezone is saved to the profile, so the chat unlock check
 * (which reads the profile) agrees with this module about "today". A missing or invalid zone is
 * ignored (never an error) and the profile timezone is used.
 */
export async function resolveTimezone(ctx: AppContext, user: UserRow, requested: string | undefined): Promise<string | null> {
  if (!requested || !isTimeZone(requested)) return user.timezone;
  if (requested !== user.timezone) await ctx.db.update(users).set({ timezone: requested }).where(eq(users.id, user.id));
  return requested;
}

/** The game-day "today" is for `gameId` for a player in `tz`. */
export function todayFor(gameId: string, now: Date, tz: string | null | undefined): string {
  const game = getGame(gameId);
  if (!game) throw new Error(`unknown game ${gameId}`);
  return gameDayFor(game.resetRule, now, tz);
}

/**
 * Has the user got a recorded result counting for `today` (or one day ahead) of this game? This is
 * the chat unlock rule. Unparseable and MANUAL rows count only while UNPARSEABLE_COUNTS_AS_DONE
 * is on (when it is off none are created, but older rows must stop counting too).
 */
export async function hasResultFor(db: Db, userId: string, gameId: string, today: string): Promise<boolean> {
  const [row] = await db
    .select({ id: results.id })
    .from(results)
    .where(
      and(
        eq(results.userId, userId),
        eq(results.gameId, gameId),
        gte(results.gameDay, today),
        UNPARSEABLE_COUNTS_AS_DONE ? undefined : eq(results.parseStatus, 'PARSED'),
      ),
    )
    .limit(1);
  return !!row;
}

/**
 * For each of `members` (each judged in their own profile timezone), the set of `gameIds` they
 * have finished on the game's current game-day. Same predicate as `hasResultFor` (including the
 * `UNPARSEABLE_COUNTS_AS_DONE` policy), batched into one query for group views.
 */
export async function completedGamesToday(
  db: Db,
  now: Date,
  members: { userId: string; timezone: string | null }[],
  gameIds: string[],
): Promise<Map<string, Set<string>>> {
  const out = new Map<string, Set<string>>(members.map((m) => [m.userId, new Set<string>()]));
  if (members.length === 0 || gameIds.length === 0) return out;
  const rows = await db
    .select({ userId: results.userId, gameId: results.gameId, gameDay: results.gameDay })
    .from(results)
    .where(
      and(
        inArray(results.userId, members.map((m) => m.userId)),
        inArray(results.gameId, gameIds),
        gte(results.gameDay, addDays(utcDate(now), -2)),
        UNPARSEABLE_COUNTS_AS_DONE ? undefined : eq(results.parseStatus, 'PARSED'),
      ),
    );
  const tz = new Map(members.map((m) => [m.userId, m.timezone]));
  for (const r of rows) {
    if (r.gameDay >= todayFor(r.gameId, now, tz.get(r.userId))) out.get(r.userId)!.add(r.gameId);
  }
  return out;
}

/**
 * Parses, validates, scores and stores a result. See the POST /results description in the spec.
 * Policy summary:
 * - Always resolves (rejections are in the body); only an unknown game id throws a 400.
 * - One result per (user, game, puzzle); a resubmit returns the original with `duplicate: true`.
 * - Unparseable text and MANUAL are stored raw, score 0, and still count as done and unlock chat
 *   (UNPARSEABLE_COUNTS_AS_DONE). A later parseable result for the same game-day upgrades them.
 */
export async function submitResult(ctx: AppContext, user: UserRow, input: SubmitInput): Promise<SubmitResultResponse> {
  const game = getGame(input.gameId);
  if (!game) throw badRequest(`Unknown gameId: ${input.gameId}`);

  const now = ctx.now();
  const tz = await resolveTimezone(ctx, user, input.timezone);
  const playerDay = gameDayFor(game.resetRule, now, tz);
  const text = input.text.trim();

  const reject = async (reason: RejectReason, puzzleId: string | null = null): Promise<SubmitResultResponse> => ({
    accepted: false,
    duplicate: false,
    puzzleId,
    score: null,
    chatUnlocked: await hasResultFor(ctx.db, user.id, game.id, playerDay),
    reason,
  });

  let kind: 'PARSED' | 'UNPARSEABLE' | 'MANUAL';
  let parsed: ParsedShare | null = null;
  if (input.source === 'MANUAL') {
    kind = 'MANUAL';
  } else {
    const out = parseShare(game.id, text);
    if (out.kind === 'wrong_game') return reject('WRONG_GAME');
    kind = out.kind === 'parsed' ? 'PARSED' : 'UNPARSEABLE';
    parsed = out.kind === 'parsed' ? out.parsed : null;
  }
  if (kind !== 'PARSED' && !UNPARSEABLE_COUNTS_AS_DONE) return reject('UNPARSEABLE');

  let puzzleKey = playerDay;
  let gameDay = playerDay;
  if (parsed) {
    const resolved = resolvePuzzle(game.id, parsed, playerDay);
    if (!resolved) return reject('WRONG_PUZZLE', parsed.puzzleKey);
    ({ puzzleKey, gameDay } = resolved);
  }

  const normalizedScore = parsed ? Math.round(parsed.normalizedScore) : 0;
  const detail: StoredDetail = parsed
    ? { summary: parsed.summary, raw: parsed.rawScore }
    : { summary: kind === 'MANUAL' ? 'Done' : 'Unscored', raw: {} };
  const values = {
    userId: user.id,
    gameId: game.id,
    puzzleKey,
    gameDay,
    source: input.source,
    parseStatus: kind,
    rawText: text,
    capturedAt: new Date(input.capturedAt),
    submittedAt: now,
    scoreDetail: detail,
    normalizedScore,
    points: Math.round(normalizedScore * game.weight),
  } satisfies typeof results.$inferInsert;

  const respond = (row: ResultRow, duplicate: boolean): SubmitResultResponse => ({
    accepted: true,
    duplicate,
    puzzleId: row.parseStatus === 'PARSED' ? row.puzzleKey : null,
    score: toScore(row),
    chatUnlocked: row.gameDay >= playerDay,
    reason: reasonFor(row),
  });

  return ctx.db.transaction(async (tx: Tx) => {
    const mine = and(eq(results.userId, user.id), eq(results.gameId, game.id));
    if (kind === 'PARSED') {
      // A real result replaces an earlier placeholder (unparseable text / "I'm done") for the same game-day.
      const [placeholder] = await tx
        .select()
        .from(results)
        .where(and(mine, eq(results.gameDay, gameDay), inArray(results.parseStatus, ['UNPARSEABLE', 'MANUAL'])));
      if (placeholder) {
        const [row] = await tx.update(results).set(values).where(eq(results.id, placeholder.id)).returning();
        return respond(row!, false);
      }
    } else {
      // A placeholder never adds to an existing result for the same game-day.
      const [anyToday] = await tx.select().from(results).where(and(mine, eq(results.gameDay, gameDay)));
      if (anyToday) return respond(anyToday, true);
    }
    const [same] = await tx.select().from(results).where(and(mine, eq(results.puzzleKey, puzzleKey)));
    if (same) return respond(same, true);

    const [row] = await tx.insert(results).values(values).onConflictDoNothing().returning();
    if (row) return respond(row, false);
    // Lost a race with a concurrent identical submit.
    const [existing] = await tx.select().from(results).where(and(mine, eq(results.puzzleKey, puzzleKey)));
    return respond(existing!, true);
  });
}

/** The caller's recorded results for each game's current game-day, in catalog order. */
export async function listTodayResults(
  ctx: AppContext,
  user: UserRow,
  timezone?: string,
): Promise<TodayResult[]> {
  const now = ctx.now();
  const tz = await resolveTimezone(ctx, user, timezone);
  const floor = addDays(utcDate(now), -2);
  const rows = await ctx.db
    .select()
    .from(results)
    .where(and(eq(results.userId, user.id), gte(results.gameDay, floor)))
    .orderBy(desc(results.gameDay), desc(results.submittedAt));

  const seen = new Set<string>();
  const out: TodayResult[] = [];
  for (const row of rows) {
    if (seen.has(row.gameId) || !getGame(row.gameId)) continue;
    if (row.gameDay < todayFor(row.gameId, now, tz)) continue;
    seen.add(row.gameId);
    out.push({
      gameId: row.gameId,
      puzzleId: row.puzzleKey,
      score: toScore(row),
      submittedAt: row.submittedAt.toISOString(),
    });
  }
  return out.sort((a, b) => gameOrder(a.gameId) - gameOrder(b.gameId));
}
