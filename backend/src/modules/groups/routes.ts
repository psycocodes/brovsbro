import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { currentAuth } from '../../plugins/auth.js';
import { createGroup, getGroup, joinGroup, leaveGroup, listMyGroups, updateGroup } from './service.js';

const name = z.string().trim().min(1).max(40);
const gameIds = z.array(z.string().min(1).max(64)).min(1).max(64);

const createBody = z.object({ name, gameIds });
const joinBody = z.object({ inviteCode: z.string().trim().min(4).max(32) });
const idParams = z.object({ id: z.uuid() });
const patchBody = z
  .object({ name, isClan: z.boolean(), gameIds })
  .partial()
  .refine((b) => Object.keys(b).length > 0, 'at least one field is required');

export function registerGroupRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  const auth = { preHandler: requireAuth };

  app.post('/groups', auth, async (req, reply) => {
    const body = parse(createBody, req.body);
    const group = await createGroup(ctx, currentAuth(req).user.id, body);
    return reply.status(201).send(group);
  });

  app.post('/groups/join', auth, async (req) => {
    const { inviteCode } = parse(joinBody, req.body);
    return joinGroup(ctx, currentAuth(req).user.id, inviteCode);
  });

  app.get('/groups', auth, async (req) => listMyGroups(ctx, currentAuth(req).user.id));

  app.get('/groups/:id', auth, async (req) => {
    const { id } = parse(idParams, req.params);
    return getGroup(ctx, currentAuth(req).user.id, id);
  });

  app.patch('/groups/:id', auth, async (req) => {
    const { id } = parse(idParams, req.params);
    const patch = parse(patchBody, req.body);
    return updateGroup(ctx, currentAuth(req).user.id, id, patch);
  });

  app.post('/groups/:id/leave', auth, async (req, reply) => {
    const { id } = parse(idParams, req.params);
    await leaveGroup(ctx, currentAuth(req).user.id, id);
    return reply.status(204).send();
  });
}
