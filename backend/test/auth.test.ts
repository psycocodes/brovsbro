import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createTestApp, type TestApp } from './helpers.js';

let t: TestApp;
beforeAll(async () => {
  t = await createTestApp();
});
afterAll(() => t.close());

describe('GET /health', () => {
  it('reports ok when the DB is reachable', async () => {
    const res = await t.api(null).get('/health');
    expect(res.status).toBe(200);
    expect(res.body).toEqual({ status: 'ok' });
  });
});

describe('auth flow', () => {
  it('start -> verify creates the user and returns a working session', async () => {
    const anon = t.api(null);
    const start = await anon.post('/auth/start', { email: ' Ada@Example.com ' });
    expect(start.status).toBe(204);
    expect(t.emails.sent.at(-1)?.to).toBe('ada@example.com');

    const code = t.emails.lastCodeFor('ada@example.com')!;
    expect(code).toMatch(/^\d{6}$/);

    const verify = await anon.post('/auth/verify', { email: 'ada@example.com', code });
    expect(verify.status).toBe(200);
    expect(verify.body.token).toMatch(/^bvb_/);
    expect(verify.body.user).toMatchObject({
      email: 'ada@example.com',
      displayName: 'ada',
      streakDays: 0,
      totalPoints: 0,
    });

    const me = await t.api(verify.body.token).get('/me');
    expect(me.status).toBe(200);
    expect(me.body.id).toBe(verify.body.user.id);
  });

  it('second login reuses the same user id', async () => {
    const a = await t.login('repeat@example.com');
    const b = await t.login('repeat@example.com');
    expect(b.user.id).toBe(a.user.id);
    expect(b.token).not.toBe(a.token);
  });

  it('codes are single-use', async () => {
    const anon = t.api(null);
    await anon.post('/auth/start', { email: 'once@example.com' });
    const code = t.emails.lastCodeFor('once@example.com')!;
    expect((await anon.post('/auth/verify', { email: 'once@example.com', code })).status).toBe(200);
    const again = await anon.post('/auth/verify', { email: 'once@example.com', code });
    expect(again.status).toBe(401);
    expect(again.body.error.code).toBe('INVALID_CODE');
  });

  it('rejects a wrong code and burns the code after 5 wrong attempts', async () => {
    const anon = t.api(null);
    await anon.post('/auth/start', { email: 'guess@example.com' });
    const code = t.emails.lastCodeFor('guess@example.com')!;
    const wrong = code === '000000' ? '111111' : '000000';
    for (let i = 0; i < 5; i++) {
      const res = await anon.post('/auth/verify', { email: 'guess@example.com', code: wrong });
      expect(res.status).toBe(401);
    }
    // Even the right code is now dead.
    const res = await anon.post('/auth/verify', { email: 'guess@example.com', code });
    expect(res.status).toBe(401);
  });

  it('codes expire after 10 minutes', async () => {
    const anon = t.api(null);
    await anon.post('/auth/start', { email: 'slow@example.com' });
    const code = t.emails.lastCodeFor('slow@example.com')!;
    t.advance(10 * 60_000 + 1000);
    const res = await anon.post('/auth/verify', { email: 'slow@example.com', code });
    expect(res.status).toBe(401);
    expect(res.body.error.code).toBe('INVALID_CODE');
  });

  it('a newer code supersedes older ones', async () => {
    const anon = t.api(null);
    await anon.post('/auth/start', { email: 'two@example.com' });
    const first = t.emails.lastCodeFor('two@example.com')!;
    t.advance(1000);
    await anon.post('/auth/start', { email: 'two@example.com' });
    const second = t.emails.lastCodeFor('two@example.com')!;
    // (1-in-a-million collision: identical codes would make the first one valid too.)
    if (first !== second) {
      expect((await anon.post('/auth/verify', { email: 'two@example.com', code: first })).status).toBe(401);
    }
    expect((await anon.post('/auth/verify', { email: 'two@example.com', code: second })).status).toBe(200);
  });

  it('rate limits code requests per email with Retry-After', async () => {
    const anon = t.api(null);
    for (let i = 0; i < 5; i++) {
      expect((await anon.post('/auth/start', { email: 'spam@example.com' })).status).toBe(204);
    }
    const blocked = await anon.post('/auth/start', { email: 'spam@example.com' });
    expect(blocked.status).toBe(429);
    expect(blocked.body.error.code).toBe('RATE_LIMITED');
    expect(Number(blocked.headers['retry-after'])).toBeGreaterThan(0);
    // Other emails are unaffected.
    expect((await anon.post('/auth/start', { email: 'calm@example.com' })).status).toBe(204);
    // And the window slides.
    t.advance(16 * 60_000);
    expect((await anon.post('/auth/start', { email: 'spam@example.com' })).status).toBe(204);
  });

  it('validates input with the standard error shape', async () => {
    const anon = t.api(null);
    const bad = await anon.post('/auth/start', { email: 'not-an-email' });
    expect(bad.status).toBe(400);
    expect(bad.body.error.code).toBe('VALIDATION_ERROR');
    const badCode = await anon.post('/auth/verify', { email: 'a@b.co', code: '12' });
    expect(badCode.status).toBe(400);
  });

  it('logout revokes the session', async () => {
    const { token } = await t.login('bye@example.com');
    expect((await t.api(token).post('/auth/logout')).status).toBe(204);
    expect((await t.api(token).get('/me')).status).toBe(401);
  });

  it('sessions expire after 90 days', async () => {
    const { token } = await t.login('old@example.com');
    t.advance(91 * 24 * 3600_000);
    expect((await t.api(token).get('/me')).status).toBe(401);
  });
});

describe('auth middleware', () => {
  it('rejects missing, malformed and unknown tokens', async () => {
    for (const token of [null, 'nope', 'bvb_unknown']) {
      const res = await t.api(token).get('/me');
      expect(res.status).toBe(401);
      expect(res.body.error.code).toBe('UNAUTHORIZED');
    }
  });
});

describe('/me', () => {
  it('PATCH updates displayName and timezone', async () => {
    const { token } = await t.login('grace@example.com');
    const res = await t.api(token).patch('/me', { displayName: '  Grace H  ', timezone: 'Asia/Kolkata' });
    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({ displayName: 'Grace H', timezone: 'Asia/Kolkata' });
    expect((await t.api(token).get('/me')).body.displayName).toBe('Grace H');
  });

  it('PATCH validates fields', async () => {
    const { token } = await t.login('val@example.com');
    const api = t.api(token);
    expect((await api.patch('/me', {})).status).toBe(400);
    expect((await api.patch('/me', { displayName: '   ' })).status).toBe(400);
    expect((await api.patch('/me', { timezone: 'Mars/Olympus' })).status).toBe(400);
  });
});

describe('GET /games', () => {
  it('returns the catalog without weights', async () => {
    const res = await t.api(null).get('/games');
    expect(res.status).toBe(200);
    const ids = res.body.map((g: { id: string }) => g.id);
    expect(ids).toContain('wordle');
    expect(ids).toContain('poople');
    for (const g of res.body) {
      expect(g).not.toHaveProperty('weight');
      expect(['SHARE_TEXT', 'MANUAL']).toContain(g.completion);
      expect(['LOCAL_MIDNIGHT', 'UTC_AT']).toContain(g.resetRule.type);
    }
    expect(res.body.find((g: { id: string }) => g.id === 'poople').resetRule).toEqual({
      type: 'UTC_AT',
      time: '08:00',
    });
    expect(res.body.find((g: { id: string }) => g.id === 'nyt-crossword').requiresAccount).toBe(true);
  });
});

describe('errors', () => {
  it('unknown routes and malformed JSON use the error shape', async () => {
    const nf = await t.api(null).get('/nope');
    expect(nf.status).toBe(404);
    expect(nf.body.error.code).toBe('NOT_FOUND');

    const res = await t.app.inject({
      method: 'POST',
      url: '/auth/start',
      headers: { 'content-type': 'application/json' },
      payload: '{bad',
    });
    expect(res.statusCode).toBe(400);
    expect(JSON.parse(res.body).error.code).toBe('VALIDATION_ERROR');
  });
});
