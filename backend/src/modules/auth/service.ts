import { and, count, desc, eq, gt, isNull, min } from 'drizzle-orm';
import type { AppContext } from '../../context.js';
import { otpCodes, sessions, users } from '../../db/schema.js';
import {
  generateOtp,
  generateSessionToken,
  hashOtp,
  hashToken,
  safeEqualHex,
} from '../../lib/crypto.js';
import { AppError, unauthorized } from '../../lib/errors.js';
import { defaultDisplayName } from '../users/service.js';

export const OTP_TTL_MS = 10 * 60_000;
/** Max codes per email per window; protects inboxes and our email bill. */
export const OTP_RATE_LIMIT = { max: 5, windowMs: 15 * 60_000 };
/** Wrong guesses allowed per code before it is burned (1M possibilities / 5 tries). */
export const OTP_MAX_ATTEMPTS = 5;
export const SESSION_TTL_MS = 90 * 24 * 3600_000;
/** Don't write last_used_at on every request. */
const TOUCH_INTERVAL_MS = 3600_000;

const INVALID_CODE = () => new AppError(401, 'INVALID_CODE', 'Invalid or expired code');

/** Creates and emails a login code. Always looks the same to the caller whether or not the user exists. */
export async function startLogin(ctx: AppContext, email: string): Promise<void> {
  const now = ctx.now();
  const windowStart = new Date(now.getTime() - OTP_RATE_LIMIT.windowMs);

  const [recent] = await ctx.db
    .select({ n: count(), oldest: min(otpCodes.createdAt) })
    .from(otpCodes)
    .where(and(eq(otpCodes.email, email), gt(otpCodes.createdAt, windowStart)));
  if (recent && recent.n >= OTP_RATE_LIMIT.max) {
    const retryAt = (recent.oldest?.getTime() ?? now.getTime()) + OTP_RATE_LIMIT.windowMs;
    const retryAfter = Math.max(1, Math.ceil((retryAt - now.getTime()) / 1000));
    throw new AppError(429, 'RATE_LIMITED', 'Too many code requests; try again later', {
      'retry-after': String(retryAfter),
    });
  }

  const code = generateOtp();
  await ctx.db.insert(otpCodes).values({
    email,
    codeHash: hashOtp(ctx.env.AUTH_SECRET, email, code),
    expiresAt: new Date(now.getTime() + OTP_TTL_MS),
    createdAt: now,
  });
  await ctx.emailSender.sendLoginCode(email, code);
}

/** Checks the code, creates the user on first login, and opens a session. */
export async function verifyLogin(ctx: AppContext, email: string, code: string) {
  const now = ctx.now();

  // Only the newest outstanding code is valid; requesting a new one supersedes older ones.
  const [otp] = await ctx.db
    .select()
    .from(otpCodes)
    .where(and(eq(otpCodes.email, email), isNull(otpCodes.consumedAt), gt(otpCodes.expiresAt, now)))
    .orderBy(desc(otpCodes.createdAt))
    .limit(1);
  if (!otp || otp.attempts >= OTP_MAX_ATTEMPTS) throw INVALID_CODE();

  if (!safeEqualHex(otp.codeHash, hashOtp(ctx.env.AUTH_SECRET, email, code))) {
    const attempts = otp.attempts + 1;
    await ctx.db
      .update(otpCodes)
      .set({ attempts, ...(attempts >= OTP_MAX_ATTEMPTS ? { consumedAt: now } : {}) })
      .where(eq(otpCodes.id, otp.id));
    throw INVALID_CODE();
  }

  // Single-use: the conditional update makes concurrent verifies race safely.
  const burned = await ctx.db
    .update(otpCodes)
    .set({ consumedAt: now })
    .where(and(eq(otpCodes.id, otp.id), isNull(otpCodes.consumedAt)))
    .returning({ id: otpCodes.id });
  if (burned.length === 0) throw INVALID_CODE();

  const user = await ctx.db.transaction(async (tx) => {
    await tx
      .insert(users)
      .values({ email, displayName: defaultDisplayName(email) })
      .onConflictDoNothing({ target: users.email });
    const [row] = await tx.select().from(users).where(eq(users.email, email));
    return row!;
  });

  const token = generateSessionToken();
  await ctx.db.insert(sessions).values({
    userId: user.id,
    tokenHash: hashToken(token),
    expiresAt: new Date(now.getTime() + SESSION_TTL_MS),
    lastUsedAt: now,
    createdAt: now,
  });
  return { token, user };
}

/** Resolves a bearer token to its user, or throws 401. */
export async function authenticateToken(ctx: AppContext, token: string) {
  const now = ctx.now();
  const [row] = await ctx.db
    .select({ session: sessions, user: users })
    .from(sessions)
    .innerJoin(users, eq(users.id, sessions.userId))
    .where(and(eq(sessions.tokenHash, hashToken(token)), gt(sessions.expiresAt, now)));
  if (!row) throw unauthorized();

  if (now.getTime() - row.session.lastUsedAt.getTime() > TOUCH_INTERVAL_MS) {
    await ctx.db.update(sessions).set({ lastUsedAt: now }).where(eq(sessions.id, row.session.id));
  }
  return { user: row.user, sessionId: row.session.id };
}

export async function logout(ctx: AppContext, sessionId: string): Promise<void> {
  await ctx.db.delete(sessions).where(eq(sessions.id, sessionId));
}
