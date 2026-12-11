import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { devices } from '../../db/schema.js';
import { parse } from '../../lib/errors.js';
import { currentAuth } from '../../plugins/auth.js';

const body = z.object({
  fcmToken: z.string().trim().min(1).max(4096),
  platform: z.enum(['ANDROID', 'IOS', 'WEB']).default('ANDROID'),
});

export function registerDeviceRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  // Upsert keyed by token: if another user registered it before (shared phone, re-login) it moves.
  app.post('/devices', { preHandler: requireAuth }, async (req, reply) => {
    const { fcmToken, platform } = parse(body, req.body);
    const now = ctx.now();
    await ctx.db
      .insert(devices)
      .values({ userId: currentAuth(req).user.id, fcmToken, platform, createdAt: now, updatedAt: now })
      .onConflictDoUpdate({
        target: devices.fcmToken,
        set: { userId: currentAuth(req).user.id, platform, updatedAt: now },
      });
    return reply.status(204).send();
  });
}
