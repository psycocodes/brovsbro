import type { FastifyInstance } from 'fastify';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { parse } from '../../lib/errors.js';
import { isTimeZone } from '../../lib/time.js';
import { currentAuth } from '../../plugins/auth.js';
import { listTodayResults, submitResult } from './service.js';

const timezone = z.string().max(64).refine(isTimeZone, 'must be an IANA time zone, e.g. Asia/Kolkata');

const submitBody = z.strictObject({
  gameId: z.string().min(1).max(64),
  text: z.string().max(4000),
  source: z.enum(['WEB_SHARE', 'CLIPBOARD', 'MANUAL', 'PASTE', 'SHARE_INTENT']),
  capturedAt: z.number().int().min(0).max(8.64e15),
  timezone: timezone.optional(),
});

const todayQuery = z.object({ timezone: timezone.optional() });

export function registerResultRoutes(app: FastifyInstance, { ctx, requireAuth }: RouteDeps): void {
  const auth = { preHandler: requireAuth };

  app.post('/results', auth, async (req) => {
    const body = parse(submitBody, req.body);
    const user = currentAuth(req).user;
    const res = await submitResult(ctx, user, body);
    // Tell the user's open chat sockets that this game's rooms just opened. Best effort: the
    // result is already stored, so a failed push must not fail the request.
    if (res.accepted && !res.duplicate && res.chatUnlocked) {
      await app.chat.notifyChatUnlocked(user.id, body.gameId).catch((err: unknown) => req.log.warn({ err }, 'chat unlock push failed'));
    }
    return res;
  });

  app.get('/results/today', auth, async (req) => {
    const { timezone: tz } = parse(todayQuery, req.query);
    return listTodayResults(ctx, currentAuth(req).user, tz);
  });
}
