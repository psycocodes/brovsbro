import { sql } from 'drizzle-orm';
import type { FastifyInstance } from 'fastify';
import type { AppContext } from '../../context.js';

export function registerHealthRoutes(app: FastifyInstance, { ctx }: { ctx: AppContext }): void {
  // Liveness + DB reachability, for load balancers and deploy checks. No auth.
  app.get('/health', async (_req, reply) => {
    try {
      await ctx.db.execute(sql`select 1`);
      return { status: 'ok' };
    } catch {
      return reply.status(503).send({ status: 'error' });
    }
  });
}
