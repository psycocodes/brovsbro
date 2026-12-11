import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { currentAuth } from '../../plugins/auth.js';
import type { ChatHub } from './pubsub.js';
import { createMessage, listMessages, listQuerySchema, postBodySchema, roomSchema } from './service.js';

const paramsSchema = z.object({ gameId: z.string(), scope: z.enum(['group', 'global']) });
const roomQuerySchema = z.object({ groupId: z.string().optional() });

function roomFrom(req: { params: unknown; query: unknown }) {
  const { gameId, scope } = parse(paramsSchema, req.params);
  const { groupId } = parse(roomQuerySchema, req.query);
  return parse(roomSchema, { gameId, scope, groupId });
}

/** GET/POST /chat/{gameId}/{scope}. The WebSocket lives in ws.ts. */
export function registerChatRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps, hub: ChatHub): void {
  const auth = { preHandler: requireAuth };

  app.get('/chat/:gameId/:scope', auth, async (req) => {
    const room = roomFrom(req);
    const opts = parse(listQuerySchema, req.query);
    return listMessages(ctx, currentAuth(req).user.id, room, opts);
  });

  app.post('/chat/:gameId/:scope', auth, async (req, reply) => {
    const room = roomFrom(req);
    const { text } = parse(postBodySchema, req.body);
    const message = await createMessage(ctx, currentAuth(req).user, room, text);
    // Delivery is best effort: the message is already stored and clients backfill over REST.
    hub.publishMessage(message).catch((err: unknown) => req.log.error({ err }, 'chat publish failed'));
    return reply.status(201).send(message);
  });
}
