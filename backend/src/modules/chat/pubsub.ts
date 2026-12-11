import type { ChatMessageDto } from './service.js';

/** Frames the server pushes to sockets (a subset of WsServerMessage in api/openapi.yaml). */
export type ChatEvent =
  | { type: 'message'; message: ChatMessageDto }
  | { type: 'chat_unlocked'; gameId: string };

export type Unsubscribe = () => void;

/**
 * Fan-out between whoever produces events (REST handlers, the results module) and the sockets
 * that deliver them. Events are plain JSON so a multi-instance implementation (Postgres
 * LISTEN/NOTIFY or Redis pub/sub) can be swapped in behind this interface without touching callers.
 */
export interface PubSub {
  publish(channel: string, event: ChatEvent): Promise<void>;
  subscribe(channel: string, handler: (event: ChatEvent) => void): Promise<Unsubscribe>;
}

/** Single-process implementation. Fine for one instance; use a shared bus when scaling out. */
export class InProcessPubSub implements PubSub {
  private readonly handlers = new Map<string, Set<(event: ChatEvent) => void>>();

  async publish(channel: string, event: ChatEvent): Promise<void> {
    for (const handler of [...(this.handlers.get(channel) ?? [])]) {
      try {
        handler(event);
      } catch {
        // One broken subscriber must not stop delivery to the others.
      }
    }
  }

  async subscribe(channel: string, handler: (event: ChatEvent) => void): Promise<Unsubscribe> {
    let set = this.handlers.get(channel);
    if (!set) this.handlers.set(channel, (set = new Set()));
    const mine = set;
    mine.add(handler);
    return () => {
      mine.delete(handler);
      if (mine.size === 0 && this.handlers.get(channel) === mine) this.handlers.delete(channel);
    };
  }

  /** Test helper: number of live handlers on a channel. */
  handlerCount(channel: string): number {
    return this.handlers.get(channel)?.size ?? 0;
  }
}

export interface RoomKey {
  gameId: string;
  scope: 'group' | 'global';
  groupId: string | null;
}

export const roomChannel = (r: RoomKey) => `room:${r.gameId}:${r.scope}:${r.groupId ?? '-'}`;
export const userChannel = (userId: string) => `user:${userId}`;

/** What other modules use to push chat events. Obtain it via `app.chat`. */
export class ChatHub {
  constructor(readonly pubsub: PubSub) {}

  publishMessage(message: ChatMessageDto): Promise<void> {
    return this.pubsub.publish(roomChannel(message), { type: 'message', message });
  }

  /**
   * Tell all of a user's open sockets that chat for `gameId` just opened. The results module
   * calls this after it accepts a result (`app.chat.notifyChatUnlocked(userId, gameId)`).
   */
  notifyChatUnlocked(userId: string, gameId: string): Promise<void> {
    return this.pubsub.publish(userChannel(userId), { type: 'chat_unlocked', gameId });
  }
}
