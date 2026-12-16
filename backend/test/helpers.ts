import type { FastifyInstance } from 'fastify';
import { buildApp } from '../src/app.js';
import { createDb } from '../src/db/client.js';
import { MemoryEmailSender } from '../src/email/sender.js';
import {
  InvalidGoogleTokenError,
  type GoogleIdentity,
  type GoogleVerifier,
} from '../src/modules/auth/google.js';

/** Google verifier double: only tokens registered in `tokens` are valid. Never touches the network. */
export class FakeGoogleVerifier implements GoogleVerifier {
  readonly tokens = new Map<string, GoogleIdentity>();
  readonly seen: string[] = [];

  async verifyIdToken(idToken: string): Promise<GoogleIdentity> {
    this.seen.push(idToken);
    const identity = this.tokens.get(idToken);
    if (!identity) throw new InvalidGoogleTokenError();
    return identity;
  }
}

export interface TestAppOptions {
  /** Defaults to a FakeGoogleVerifier; pass `null` to build an app with Google sign-in unconfigured. */
  google?: GoogleVerifier | null;
}

export interface TestApp {
  app: FastifyInstance;
  /** The verifier injected into the app (a FakeGoogleVerifier unless overridden). */
  google: GoogleVerifier | null;
  emails: MemoryEmailSender;
  /** Move the injected clock forward. */
  advance(ms: number): void;
  /** Runs the full OTP flow; returns the session token and user. */
  login(email: string): Promise<{ token: string; user: { id: string; email: string; displayName: string } }>;
  /** Fetches with `Authorization: Bearer` and returns a typed-ish response. */
  api(token: string | null): Api;
  close(): Promise<void>;
}

export interface Api {
  get(url: string): Promise<Res>;
  post(url: string, body?: unknown): Promise<Res>;
  patch(url: string, body?: unknown): Promise<Res>;
}

export interface Res {
  status: number;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  body: any;
  headers: Record<string, unknown>;
}

/** A fresh in-memory PGlite + app per call. Use one per test file (beforeAll). */
export async function createTestApp(opts: TestAppOptions = {}): Promise<TestApp> {
  const google = opts.google === undefined ? new FakeGoogleVerifier() : opts.google;
  const handle = await createDb({ DATABASE_URL: undefined, DATA_DIR: '' }, { memory: true });
  await handle.migrate();
  const emails = new MemoryEmailSender();
  let nowMs = Date.parse('2026-12-11T12:00:00Z');
  const app = await buildApp({
    ctx: {
      db: handle.db,
      env: { AUTH_SECRET: 'test-secret', NODE_ENV: 'test' },
      emailSender: emails,
      ...(google ? { googleVerifier: google } : {}),
      now: () => new Date(nowMs),
    },
  });
  await app.ready();

  const api = (token: string | null): Api => {
    const call = async (method: 'GET' | 'POST' | 'PATCH', url: string, body?: unknown): Promise<Res> => {
      const res = await app.inject({
        method,
        url,
        headers: token ? { authorization: `Bearer ${token}` } : {},
        ...(body !== undefined ? { payload: body as object } : {}),
      });
      const text = res.body;
      return {
        status: res.statusCode,
        body: text ? JSON.parse(text) : undefined,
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
    google,
    emails,
    advance: (ms) => {
      nowMs += ms;
    },
    api,
    async login(email) {
      const anon = api(null);
      const start = await anon.post('/auth/start', { email });
      if (start.status !== 204) throw new Error(`auth/start failed: ${start.status}`);
      const code = emails.lastCodeFor(email.toLowerCase());
      const verify = await anon.post('/auth/verify', { email, code });
      if (verify.status !== 200) throw new Error(`auth/verify failed: ${verify.status}`);
      return verify.body;
    },
    async close() {
      await app.close();
      await handle.close();
    },
  };
}
