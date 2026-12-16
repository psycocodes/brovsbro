import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { isTimeZone } from '../../lib/time.js';
import { currentAuth } from '../../plugins/auth.js';
import { displayNameSchema, toProfile, updateProfile } from './service.js';

const patchBody = z
  .object({
    displayName: displayNameSchema,
    timezone: z.string().max(64).refine(isTimeZone, 'must be an IANA time zone, e.g. Asia/Kolkata'),
  })
  .partial()
  .refine((b) => Object.keys(b).length > 0, 'at least one field is required');

export function registerUserRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  app.get('/me', { preHandler: requireAuth }, async (req) => {
    return toProfile(ctx, currentAuth(req).user);
  });

  app.patch('/me', { preHandler: requireAuth }, async (req) => {
    const patch = parse(patchBody, req.body);
    const user = await updateProfile(ctx, currentAuth(req).user.id, patch);
    return toProfile(ctx, user);
  });
}
