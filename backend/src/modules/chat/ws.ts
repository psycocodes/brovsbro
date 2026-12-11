import type { FastifyInstance } from 'fastify';
import type { WebSocket } from 'ws';
import { z } from 'zod';
import type { RouteDeps } from '../../context.js';
import { AppError, unauthorized, type ErrorCode } from '../../lib/errors.js';
import { authenticateToken } from '../auth/service.js';
import { roomChannel, userChannel, type ChatEvent, type ChatHub, type Unsubscribe } from './pubsub.js';
import { authorizeRoom, roomSchema } from './service.js';

export interface RealtimeOptions {
  /** How long a new socket may stay unauthenticated. */
  authTimeoutMs: number;
  /** Sockets that send nothing for this long are closed (clients ping every 30 s). */
  idleTimeoutMs: number;
  /** Subscriptions per socket. */
  maxSubscriptions: number;
}

export const DEFAULT_REALTIME: RealtimeOptions = {
  authTimeoutMs: 5_000,
  idleTimeoutMs: 60_000,
  maxSubscriptions: 64,
};

/** Application close codes (4000-4999 are free for apps). */
export const WS_CLOSE = { UNAUTHORIZED: 4401, IDLE: 4408, TOO_LARGE: 1009 } as const;

const ref = z.string().max(64).optional();
const roomFields = {
  gameId: z.string().min(1).max(64),
  scope: z.enum(['group', 'global']),
  groupId: z.uuid().optional(),
};
const clientFrame = z.discriminatedUnion('type', [
  z.object({ type: z.literal('auth'), token: z.string().min(1).max(512) }),
  z.object({ type: z.literal('subscribe'), ref, ...roomFields }),
  z.object({ type: z.literal('unsubscribe'), ...roomFields }),
  z.object({ type: z.literal('ping') }),
]);

type ServerFrame =
  | { type: 'ready'; userId: string }
  | { type: 'subscribed' | 'unsubscribed'; ref?: string; gameId: string; scope: 'group' | 'global'; groupId: string | null }
  | { type: 'error'; ref?: string; error: { code: ErrorCode; message: string } }
  | { type: 'pong' }
  | ChatEvent;

/** GET /chat/ws. Protocol: see the path description in api/openapi.yaml. */
export function registerChatSocket(
  app: FastifyInstance,
  { ctx }: RouteDeps,
  hub: ChatHub,
  opts: RealtimeOptions,
): void {
  app.get('/chat/ws', { websocket: true }, (socket: WebSocket, req) => {
    let userId: string | null = null;
    let closed = false;
    const subs = new Map<string, Unsubscribe>();
    let unsubUser: Unsubscribe | null = null;
    let idleTimer: NodeJS.Timeout | undefined;
    let authTimer: NodeJS.Timeout | undefined;

    const send = (frame: ServerFrame) => {
      if (socket.readyState === socket.OPEN) socket.send(JSON.stringify(frame));
    };
    const sendError = (err: unknown, refValue?: string) => {
      const known = err instanceof AppError;
      if (!known) req.log.error({ err }, 'chat socket error');
      send({
        type: 'error',
        ...(refValue ? { ref: refValue } : {}),
        error: known
          ? { code: err.code, message: err.message }
          : { code: 'INTERNAL', message: 'Internal server error' },
      });
    };
    const resetIdle = () => {
      clearTimeout(idleTimer);
      idleTimer = setTimeout(() => socket.close(WS_CLOSE.IDLE, 'idle'), opts.idleTimeoutMs);
      idleTimer.unref();
    };
    const failAuth = (message = 'Missing or invalid bearer token') => {
      sendError(unauthorized(message));
      socket.close(WS_CLOSE.UNAUTHORIZED, 'unauthorized');
    };

    const authenticate = async (token: string) => {
      const { user } = await authenticateToken(ctx, token);
      if (closed) return;
      clearTimeout(authTimer);
      userId = user.id;
      unsubUser = await hub.pubsub.subscribe(userChannel(user.id), send);
      if (closed) unsubUser();
      send({ type: 'ready', userId: user.id });
    };

    const handle = async (raw: string) => {
      let json: unknown;
      try {
        json = JSON.parse(raw);
      } catch {
        return sendError(new AppError(400, 'VALIDATION_ERROR', 'Frames must be JSON'));
      }
      const frameRef =
        typeof (json as { ref?: unknown } | null)?.ref === 'string'
          ? (json as { ref: string }).ref.slice(0, 64)
          : undefined;
      const parsed = clientFrame.safeParse(json);
      if (!parsed.success) {
        const message = parsed.error.issues
          .map((i) => (i.path.length ? `${i.path.join('.')}: ${i.message}` : i.message))
          .join('; ');
        return sendError(new AppError(400, 'VALIDATION_ERROR', message), frameRef);
      }
      const frame = parsed.data;

      if (frame.type === 'ping') return send({ type: 'pong' });
      if (frame.type === 'auth') {
        if (userId) return sendError(new AppError(400, 'VALIDATION_ERROR', 'Already authenticated'));
        try {
          return await authenticate(frame.token);
        } catch (err) {
          if (err instanceof AppError && err.code === 'UNAUTHORIZED') return failAuth();
          throw err;
        }
      }
      if (!userId) return failAuth('Send an auth frame first');

      const room = roomSchema.safeParse(frame);
      if (!room.success) {
        const message = room.error.issues.map((i) => `${i.path.join('.')}: ${i.message}`).join('; ');
        return sendError(new AppError(400, 'VALIDATION_ERROR', message), frameRef);
      }
      const key = { gameId: room.data.gameId, scope: room.data.scope, groupId: room.data.groupId ?? null };
      const channel = roomChannel(key);

      if (frame.type === 'unsubscribe') {
        subs.get(channel)?.();
        subs.delete(channel);
        return send({ type: 'unsubscribed', ...key });
      }

      try {
        await authorizeRoom(ctx, userId, room.data);
        if (!subs.has(channel)) {
          if (subs.size >= opts.maxSubscriptions) {
            throw new AppError(400, 'VALIDATION_ERROR', `At most ${opts.maxSubscriptions} subscriptions per socket`);
          }
          const unsub = await hub.pubsub.subscribe(channel, send);
          if (closed) return unsub();
          subs.set(channel, unsub);
        }
        send({ type: 'subscribed', ...(frame.ref ? { ref: frame.ref } : {}), ...key });
      } catch (err) {
        sendError(err, frame.ref);
      }
    };

    // Frames are handled one at a time so `auth` always completes before a following `subscribe`.
    let queue: Promise<void> = Promise.resolve();
    socket.on('message', (data: Buffer, isBinary: boolean) => {
      resetIdle();
      if (isBinary) return sendError(new AppError(400, 'VALIDATION_ERROR', 'Binary frames are not supported'));
      const raw = data.toString('utf8');
      queue = queue.then(() => handle(raw)).catch((err: unknown) => sendError(err));
    });

    socket.on('close', () => {
      closed = true;
      clearTimeout(idleTimer);
      clearTimeout(authTimer);
      for (const unsub of subs.values()) unsub();
      subs.clear();
      unsubUser?.();
    });

    resetIdle();
    // Native clients may authenticate on the upgrade request instead of sending an auth frame.
    const header = req.headers.authorization;
    const match = header ? /^Bearer\s+(\S+)$/i.exec(header) : null;
    if (match?.[1]) {
      queue = queue.then(() => authenticate(match[1]!)).catch(() => failAuth());
    } else {
      authTimer = setTimeout(() => failAuth('No auth frame received'), opts.authTimeoutMs);
      authTimer.unref();
    }
  });
}
