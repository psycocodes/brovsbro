import { sql } from 'drizzle-orm';
import {
  bigint,
  check,
  boolean,
  date,
  index,
  integer,
  jsonb,
  pgEnum,
  pgTable,
  primaryKey,
  text,
  timestamp,
  unique,
  uuid,
} from 'drizzle-orm/pg-core';

/*
 * Schema for everything backend/api/openapi.yaml needs. Auth, users, games and groups are
 * implemented; results, chat_messages and devices are created now so later work only adds code.
 * Change this file, then run `npm run db:generate` to produce a SQL migration in ./drizzle.
 */

const createdAt = () => timestamp('created_at', { withTimezone: true }).notNull().defaultNow();

// ---- Identity ---------------------------------------------------------------------------------

export const users = pgTable('users', {
  id: uuid('id').primaryKey().defaultRandom(),
  /** Lowercased. The single identity across all games. */
  email: text('email').notNull().unique(),
  displayName: text('display_name').notNull(),
  /** IANA zone, e.g. "Asia/Kolkata". Used for LOCAL_MIDNIGHT reset rules. */
  timezone: text('timezone'),
  createdAt: createdAt(),
});

/** One-time login codes. Only an HMAC of the code is stored. */
export const otpCodes = pgTable(
  'otp_codes',
  {
    id: uuid('id').primaryKey().defaultRandom(),
    email: text('email').notNull(),
    codeHash: text('code_hash').notNull(),
    expiresAt: timestamp('expires_at', { withTimezone: true }).notNull(),
    /** Wrong guesses so far; the code is burned after too many. */
    attempts: integer('attempts').notNull().default(0),
    consumedAt: timestamp('consumed_at', { withTimezone: true }),
    createdAt: createdAt(),
  },
  (t) => [index('otp_codes_email_created_idx').on(t.email, t.createdAt)],
);

/** Opaque bearer sessions. Only the SHA-256 of the token is stored. */
export const sessions = pgTable(
  'sessions',
  {
    id: uuid('id').primaryKey().defaultRandom(),
    userId: uuid('user_id')
      .notNull()
      .references(() => users.id, { onDelete: 'cascade' }),
    tokenHash: text('token_hash').notNull().unique(),
    expiresAt: timestamp('expires_at', { withTimezone: true }).notNull(),
    lastUsedAt: timestamp('last_used_at', { withTimezone: true }).notNull().defaultNow(),
    createdAt: createdAt(),
  },
  (t) => [index('sessions_user_idx').on(t.userId)],
);

// ---- Games ------------------------------------------------------------------------------------

/**
 * Mirror of src/config/games.ts so other tables can have foreign keys. Rows are upserted on
 * boot (syncGames). The config file stays the source of truth (URL, weight, reset rule, ...).
 */
export const games = pgTable('games', {
  id: text('id').primaryKey(),
  name: text('name').notNull(),
});

// ---- Groups / clans ---------------------------------------------------------------------------

export const groups = pgTable('groups', {
  id: uuid('id').primaryKey().defaultRandom(),
  name: text('name').notNull(),
  /** Shared out-of-band (link, WhatsApp). Upper-case, unambiguous alphabet. */
  inviteCode: text('invite_code').notNull().unique(),
  /** When true the group also appears on the global clan leaderboard. */
  isClan: boolean('is_clan').notNull().default(false),
  createdBy: uuid('created_by')
    .notNull()
    .references(() => users.id),
  createdAt: createdAt(),
});

export const groupMembers = pgTable(
  'group_members',
  {
    groupId: uuid('group_id')
      .notNull()
      .references(() => groups.id, { onDelete: 'cascade' }),
    userId: uuid('user_id')
      .notNull()
      .references(() => users.id, { onDelete: 'cascade' }),
    joinedAt: timestamp('joined_at', { withTimezone: true }).notNull().defaultNow(),
  },
  (t) => [primaryKey({ columns: [t.groupId, t.userId] }), index('group_members_user_idx').on(t.userId)],
);

/** The games a group plays; chosen by the creator. */
export const groupGames = pgTable(
  'group_games',
  {
    groupId: uuid('group_id')
      .notNull()
      .references(() => groups.id, { onDelete: 'cascade' }),
    gameId: text('game_id')
      .notNull()
      .references(() => games.id),
  },
  (t) => [primaryKey({ columns: [t.groupId, t.gameId] })],
);

// ---- Results ----------------------------------------------------------------------------------

export const resultSource = pgEnum('result_source', [
  'WEB_SHARE',
  'CLIPBOARD',
  'MANUAL',
  'PASTE',
  'SHARE_INTENT',
]);
export const parseStatus = pgEnum('result_parse_status', ['PARSED', 'UNPARSEABLE', 'MANUAL']);

/**
 * One row per (user, game, puzzle). `puzzleKey` is the game's puzzle id/number or the reset-rule
 * day ("2026-12-11") when the game has no number. Idempotency comes from the unique constraint.
 */
export const results = pgTable(
  'results',
  {
    id: uuid('id').primaryKey().defaultRandom(),
    userId: uuid('user_id')
      .notNull()
      .references(() => users.id, { onDelete: 'cascade' }),
    gameId: text('game_id')
      .notNull()
      .references(() => games.id),
    puzzleKey: text('puzzle_key').notNull(),
    /**
     * The game-day (calendar date label under the game's reset rule) this result belongs to.
     * Streaks, "today" and the group bonus all group by it. For numbered/dated puzzles it is the
     * puzzle's own date; otherwise the player's game-day at submission.
     */
    gameDay: date('game_day', { mode: 'string' }).notNull(),
    source: resultSource('source').notNull(),
    parseStatus: parseStatus('parse_status').notNull(),
    /** Raw captured share text (<= 4000 chars), kept so parsers can be re-run. */
    rawText: text('raw_text').notNull(),
    /** Device clock; informational only. */
    capturedAt: timestamp('captured_at', { withTimezone: true }).notNull(),
    submittedAt: timestamp('submitted_at', { withTimezone: true }).notNull().defaultNow(),
    /** Parser output, shape is per game (guesses, time, percent, ...). */
    scoreDetail: jsonb('score_detail'),
    /** 0..100 from the parser's curve (config/scoring.ts); points = this * game weight. */
    normalizedScore: integer('normalized_score').notNull().default(0),
    /** Points awarded for the result itself (before streak/group bonuses). */
    points: integer('points').notNull().default(0),
  },
  (t) => [
    unique('results_user_game_puzzle_uq').on(t.userId, t.gameId, t.puzzleKey),
    index('results_user_submitted_idx').on(t.userId, t.submittedAt),
    index('results_game_puzzle_idx').on(t.gameId, t.puzzleKey),
    index('results_user_game_day_idx').on(t.userId, t.gameDay),
  ],
);

// ---- Chat -------------------------------------------------------------------------------------

export const chatScope = pgEnum('chat_scope', ['GROUP', 'GLOBAL']);

/** Post-game chat. Room = (gameId, scope, groupId, puzzleKey); one room per game per day. */
export const chatMessages = pgTable(
  'chat_messages',
  {
    /** Monotonic, so it doubles as the pagination cursor. */
    id: bigint('id', { mode: 'number' }).primaryKey().generatedAlwaysAsIdentity(),
    gameId: text('game_id')
      .notNull()
      .references(() => games.id),
    scope: chatScope('scope').notNull(),
    /** Null for GLOBAL scope. */
    groupId: uuid('group_id').references(() => groups.id, { onDelete: 'cascade' }),
    userId: uuid('user_id')
      .notNull()
      .references(() => users.id, { onDelete: 'cascade' }),
    text: text('text').notNull(),
    createdAt: createdAt(),
  },
  (t) => [
    index('chat_room_idx').on(t.gameId, t.scope, t.groupId, t.id),
    // GLOBAL rows must have no group; GROUP rows must have one.
    check('chat_scope_group_ck', sql`(${t.scope} = 'GLOBAL') = (${t.groupId} IS NULL)`),
  ],
);

// ---- Push -------------------------------------------------------------------------------------

export const devicePlatform = pgEnum('device_platform', ['ANDROID', 'IOS', 'WEB']);

export const devices = pgTable(
  'devices',
  {
    id: uuid('id').primaryKey().defaultRandom(),
    userId: uuid('user_id')
      .notNull()
      .references(() => users.id, { onDelete: 'cascade' }),
    fcmToken: text('fcm_token').notNull().unique(),
    platform: devicePlatform('platform').notNull(),
    createdAt: createdAt(),
    updatedAt: timestamp('updated_at', { withTimezone: true }).notNull().defaultNow(),
  },
  (t) => [index('devices_user_idx').on(t.userId)],
);
