import cors from '@fastify/cors';
import websocket from '@fastify/websocket';
import Fastify, { type FastifyInstance, type FastifyServerOptions } from 'fastify';
import type { AppContext, RouteDeps } from './context.js';
import { registerErrorHandling } from './lib/errors.js';
import { registerAuthRoutes } from './modules/auth/routes.js';
import { registerChat, type ChatOptions } from './modules/chat/index.js';
import { registerDeviceRoutes } from './modules/devices/routes.js';
import { registerInviteRoutes } from './modules/invite/routes.js';
import { registerGameRoutes } from './modules/games/routes.js';
import { registerGroupRoutes } from './modules/groups/routes.js';
import { registerHealthRoutes } from './modules/health/routes.js';
import { registerLeaderboardRoutes } from './modules/leaderboards/routes.js';
import { registerResultRoutes } from './modules/results/routes.js';
import { registerUserRoutes } from './modules/users/routes.js';
import { makeRequireAuth } from './plugins/auth.js';

export interface BuildAppOptions {
  ctx: AppContext;
  logger?: FastifyServerOptions['logger'];
  /** Allowed CORS origins; `*` or omitted means any origin. */
  corsOrigins?: string[];
  /** Web app base URL for the invite page's browser fallback link. */
  webAppUrl?: string;
  /** Chat realtime knobs (pub/sub implementation, socket timeouts). Tests shorten the timeouts. */
  chat?: ChatOptions;
}

/**
 * Builds the Fastify app without listening, so tests can use `app.inject` and server.ts can
 * listen. New feature areas: add `src/modules/<area>/{routes,service}.ts` and register it below.
 */
export async function buildApp(opts: BuildAppOptions): Promise<FastifyInstance> {
  const { ctx } = opts;
  const app = Fastify({ logger: opts.logger ?? false, bodyLimit: 64 * 1024 });

  registerErrorHandling(app);
  const origins = opts.corsOrigins;
  await app.register(cors, {
    origin: !origins || origins.includes('*') ? true : origins,
    methods: ['GET', 'POST', 'PATCH', 'DELETE', 'OPTIONS'],
  });

  // Small frame cap: clients only send auth/subscribe/ping; chat text goes over REST.
  await app.register(websocket, { options: { maxPayload: 16 * 1024 } });

  const deps: RouteDeps = { ctx, requireAuth: makeRequireAuth(ctx) };
  registerHealthRoutes(app, deps);
  registerAuthRoutes(app, deps);
  registerUserRoutes(app, deps);
  registerGameRoutes(app);
  registerGroupRoutes(app, deps);
  registerDeviceRoutes(app, deps);
  registerInviteRoutes(app, deps, { webAppUrl: opts.webAppUrl ?? 'http://localhost:5173' });
  // Chat: REST + WebSocket. Other modules push events through `app.chat` (see chat/index.ts).
  registerChat(app, deps, opts.chat);
  // Results notify chat (`app.chat`) when a result unlocks a room, so register after registerChat.
  registerResultRoutes(app, deps);
  registerLeaderboardRoutes(app, deps);

  return app;
}
