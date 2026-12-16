import type { FastifyReply, FastifyRequest } from 'fastify';
import type { Env } from './config/env.js';
import type { Db } from './db/client.js';
import type { EmailSender } from './email/sender.js';
import type { GoogleVerifier } from './modules/auth/google.js';

/**
 * Everything a service needs, passed explicitly (no globals) so tests can swap pieces:
 * an in-memory DB, a MemoryEmailSender, and a controllable clock.
 */
export interface AppContext {
  db: Db;
  env: Pick<Env, 'AUTH_SECRET' | 'NODE_ENV'>;
  emailSender: EmailSender;
  /** Absent when GOOGLE_CLIENT_IDS is unset; POST /auth/google then answers 503 GOOGLE_NOT_CONFIGURED. */
  googleVerifier?: GoogleVerifier;
  /** Injectable clock. Services must use this instead of `new Date()`. */
  now: () => Date;
}

/** What every module's `registerRoutes` receives. `requireAuth` is a Fastify preHandler. */
export interface RouteDeps {
  ctx: AppContext;
  requireAuth: (req: FastifyRequest, reply: FastifyReply) => Promise<void>;
}
