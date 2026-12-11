import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { currentAuth } from '../../plugins/auth.js';
import { toProfile } from '../users/service.js';
import { logout, startLogin, verifyLogin } from './service.js';

const email = z.string().trim().toLowerCase().pipe(z.email().max(254));
const startBody = z.object({ email });
const verifyBody = z.object({ email, code: z.string().trim().regex(/^\d{6}$/, 'code must be 6 digits') });

export function registerAuthRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  app.post('/auth/start', async (req, reply) => {
    const { email } = parse(startBody, req.body);
    await startLogin(ctx, email);
    return reply.status(204).send();
  });

  app.post('/auth/verify', async (req) => {
    const { email, code } = parse(verifyBody, req.body);
    const { token, user } = await verifyLogin(ctx, email, code);
    return { token, user: await toProfile(ctx, user) };
  });

  app.post('/auth/logout', { preHandler: requireAuth }, async (req, reply) => {
    await logout(ctx, currentAuth(req).sessionId);
    return reply.status(204).send();
  });
}
