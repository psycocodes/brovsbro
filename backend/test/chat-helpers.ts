import type { FastifyInstance } from 'fastify';
import { WebSocket } from 'ws';
import { buildApp, type BuildAppOptions } from '../src/app.js';
import { createDb } from '../src/db/client.js';
import type { Db } from '../src/db/client.js';
import { MemoryEmailSender } from '../src/email/sender.js';
import { results } from '../src/db/schema.js';
import type { Api, TestApp } from './helpers.js';

export interface ChatTestApp extends TestApp {
  db: Db;
  /** Inserts a result row the way the results module will (accepted by default). */
  seedResult(
    userId: string,
    gameId: string,
    opts?: { status?: 'PARSED' | 'UNPARSEABLE' | 'MANUAL'; submittedAt?: Date; puzzleKey?: string },
  ): Promise<void>;
  /** Starts a real HTTP listener and returns the ws:// URL for /chat/ws. */
  listen(): Promise<string>;
  setNow(iso: string): void;
}

/**
 * Like createTestApp() but also exposes the DB (to seed `results` directly), a settable clock,
 * and chat/webAppUrl options. The sibling results module is not needed.
 */
export async function createChatTestApp(
  extra: Pick<BuildAppOptions, 'chat' | 'webAppUrl'> = {},
): Promise<ChatTestApp> {
  const handle = await createDb({ DATABASE_URL: undefined, DATA_DIR: '' }, { memory: true });
  await handle.migrate();
  const emails = new MemoryEmailSender();
  let nowMs = Date.parse('2026-12-11T12:00:00Z');
  const app: FastifyInstance = await buildApp({
    ctx: {
      db: handle.db,
      env: { AUTH_SECRET: 'test-secret', NODE_ENV: 'test' },
      emailSender: emails,
      now: () => new Date(nowMs),
    },
    ...extra,
  });
  await app.ready();

  const api = (token: string | null): Api => {
    const call = async (method: 'GET' | 'POST' | 'PATCH', url: string, body?: unknown) => {
      const res = await app.inject({
        method,
        url,
        headers: token ? { authorization: `Bearer ${token}` } : {},
        ...(body !== undefined ? { payload: body as object } : {}),
      });
      const type = String(res.headers['content-type'] ?? '');
      return {
        status: res.statusCode,
        body: res.body && type.includes('json') ? JSON.parse(res.body) : res.body,
        headers: res.headers,
      };
    };
    return {
      get: (url) => call('GET', url),
      post: (url, body) => call('POST', url, body),
      patch: (url, body) => call('PATCH', url, body),
    };
  };

  return {
    app,
    google: null,
    db: handle.db,
    emails,
    advance: (ms) => {
      nowMs += ms;
    },
    setNow: (iso) => {
      nowMs = Date.parse(iso);
    },
    api,
    async login(email) {
      const anon = api(null);
      await anon.post('/auth/start', { email });
      const code = emails.lastCodeFor(email.toLowerCase());
      const verify = await anon.post('/auth/verify', { email, code });
      if (verify.status !== 200) throw new Error(`auth/verify failed: ${verify.status}`);
      return verify.body;
    },
    async seedResult(userId, gameId, opts = {}) {
      await handle.db.insert(results).values({
        userId,
        gameId,
        puzzleKey: opts.puzzleKey ?? `p-${Math.random().toString(36).slice(2)}`,
        gameDay: (opts.submittedAt ?? new Date(nowMs)).toISOString().slice(0, 10),
        source: 'PASTE',
        parseStatus: opts.status ?? 'PARSED',
        rawText: 'seeded',
        capturedAt: new Date(nowMs),
        submittedAt: opts.submittedAt ?? new Date(nowMs),
      });
    },
    async listen() {
      const address = await app.listen({ port: 0, host: '127.0.0.1' });
      return address.replace(/^http/, 'ws') + '/chat/ws';
    },
    async close() {
      await app.close();
      await handle.close();
    },
  };
}

/** A ws client that records every JSON frame and lets tests await specific ones. */
export class TestSocket {
  readonly frames: any[] = [];
  private waiters: { match: (f: any) => boolean; resolve: (f: any) => void }[] = [];
  readonly closed: Promise<{ code: number }>;
  readonly ws: WebSocket;

  constructor(url: string, headers: Record<string, string> = {}) {
    this.ws = new WebSocket(url, { headers });
    this.ws.on('message', (data) => {
      const frame = JSON.parse(data.toString());
      this.frames.push(frame);
      this.waiters = this.waiters.filter((w) => {
        if (!w.match(frame)) return true;
        w.resolve(frame);
        return false;
      });
    });
    this.closed = new Promise((resolve) => this.ws.on('close', (code) => resolve({ code })));
  }

  open(): Promise<void> {
    return new Promise((resolve, reject) => {
      this.ws.once('open', () => resolve());
      this.ws.once('error', reject);
    });
  }

  send(frame: unknown): void {
    this.ws.send(typeof frame === 'string' ? frame : JSON.stringify(frame));
  }

  /** Resolves with the next frame (past or future) matching the predicate; fails after 3 s. */
  waitFor(match: (f: any) => boolean, ms = 3000): Promise<any> {
    const seen = this.frames.find(match);
    if (seen) return Promise.resolve(seen);
    return new Promise((resolve, reject) => {
      const timer = setTimeout(
        () => reject(new Error(`timed out waiting for frame; got ${JSON.stringify(this.frames)}`)),
        ms,
      );
      this.waiters.push({
        match,
        resolve: (f) => {
          clearTimeout(timer);
          resolve(f);
        },
      });
    });
  }

  type(t: string) {
    return this.waitFor((f) => f.type === t);
  }

  close(): void {
    this.ws.close();
  }
}
