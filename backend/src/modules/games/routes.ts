import type { FastifyInstance } from 'fastify';
import { GAMES, toPublicGame } from '../../config/games.js';

export function registerGameRoutes(app: FastifyInstance): void {
  // Static catalog from src/config/games.ts, public so clients can show it before sign-in.
  // Weights are deliberately stripped.
  app.get('/games', async () => GAMES.map(toPublicGame));
}
