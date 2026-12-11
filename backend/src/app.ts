import cors from '@fastify/cors';
import Fastify, { type FastifyInstance, type FastifyServerOptions } from 'fastify';
import type { AppContext, RouteDeps } from './context.js';
import { registerErrorHandling } from './lib/errors.js';
import { registerAuthRoutes } from './modules/auth/routes.js';
import { registerGameRoutes } from './modules/games/routes.js';
import { registerGroupRoutes } from './modules/groups/routes.js';
import { registerHealthRoutes } from './modules/health/routes.js';
import { registerUserRoutes } from './modules/users/routes.js';
import { makeRequireAuth } from './plugins/auth.js';

export interface BuildAppOptions {
  ctx: AppContext;
  logger?: FastifyServerOptions['logger'];
  /** Allowed CORS origins; `*` or omitted means any origin. */
  corsOrigins?: string[];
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

  const deps: RouteDeps = { ctx, requireAuth: makeRequireAuth(ctx) };
  registerHealthRoutes(app, deps);
  registerAuthRoutes(app, deps);
  registerUserRoutes(app, deps);
  registerGameRoutes(app);
  registerGroupRoutes(app, deps);
  // TODO(next): results, leaderboards, chat (+ /chat/ws), devices. See api/openapi.yaml.

  return app;
}
