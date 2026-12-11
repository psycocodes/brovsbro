import type { FastifyReply, FastifyRequest } from 'fastify';
import type { AppContext } from '../context.js';
import type { users } from '../db/schema.js';
import { unauthorized } from '../lib/errors.js';
import { authenticateToken } from '../modules/auth/service.js';

declare module 'fastify' {
  interface FastifyRequest {
    /** Set by requireAuth. */
    auth?: { user: typeof users.$inferSelect; sessionId: string };
  }
}

/** The authenticated caller; throws 401 if the route forgot requireAuth. */
export function currentAuth(req: FastifyRequest) {
  if (!req.auth) throw unauthorized();
  return req.auth;
}

/** Builds a preHandler enforcing `Authorization: Bearer <token>`. */
export function makeRequireAuth(ctx: AppContext) {
  return async function requireAuth(req: FastifyRequest, _reply: FastifyReply): Promise<void> {
    const header = req.headers.authorization;
    const match = header ? /^Bearer\s+(\S+)$/i.exec(header) : null;
    if (!match?.[1]) throw unauthorized();
    req.auth = await authenticateToken(ctx, match[1]);
  };
}
