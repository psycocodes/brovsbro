import type { FastifyInstance } from 'fastify';
import type { RouteDeps } from '../../context.js';
import { ChatHub, InProcessPubSub, type PubSub } from './pubsub.js';
import { registerChatRoutes } from './routes.js';
import { DEFAULT_REALTIME, registerChatSocket, type RealtimeOptions } from './ws.js';

declare module 'fastify' {
  interface FastifyInstance {
    /** Push chat events (e.g. `app.chat.notifyChatUnlocked(userId, gameId)` from the results module). */
    chat: ChatHub;
  }
}

export interface ChatOptions {
  /** Swap for a shared bus (Postgres LISTEN/NOTIFY, Redis) to run more than one instance. */
  pubsub?: PubSub;
  realtime?: Partial<RealtimeOptions>;
}

export function registerChat(app: FastifyInstance, deps: RouteDeps, opts: ChatOptions = {}): ChatHub {
  const hub = new ChatHub(opts.pubsub ?? new InProcessPubSub());
  app.decorate('chat', hub);
  registerChatRoutes(app, deps, hub);
  registerChatSocket(app, deps, hub, { ...DEFAULT_REALTIME, ...opts.realtime });
  return hub;
}
