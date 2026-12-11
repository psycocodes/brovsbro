import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { currentAuth } from '../../plugins/auth.js';
import { getClanLeaderboard, getGroupLeaderboard, getGroupToday, getPlayerLeaderboard } from './service.js';

const period = z.enum(['day', 'week', 'all']).default('all');
const page = {
  limit: z.coerce.number().int().min(1).max(100).default(50),
  offset: z.coerce.number().int().min(0).default(0),
};
const globalQuery = z.object({ period, ...page });
const groupQuery = z.object({ period });
const idParams = z.object({ id: z.uuid() });

export function registerLeaderboardRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  const auth = { preHandler: requireAuth };

  app.get('/leaderboards/players', auth, async (req) => {
    const q = parse(globalQuery, req.query);
    return getPlayerLeaderboard(ctx, currentAuth(req).user.id, q.period, q.limit, q.offset);
  });

  app.get('/leaderboards/clans', auth, async (req) => {
    const q = parse(globalQuery, req.query);
    return getClanLeaderboard(ctx, currentAuth(req).user.id, q.period, q.limit, q.offset);
  });

  app.get('/groups/:id/today', auth, async (req) => {
    const { id } = parse(idParams, req.params);
    return getGroupToday(ctx, currentAuth(req).user.id, id);
  });

  app.get('/groups/:id/leaderboard', auth, async (req) => {
    const { id } = parse(idParams, req.params);
    const q = parse(groupQuery, req.query);
    return getGroupLeaderboard(ctx, currentAuth(req).user.id, id, q.period);
  });
}
