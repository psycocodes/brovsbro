import { eq } from 'drizzle-orm';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { devices } from '../src/db/schema.js';
import { loadEnv } from '../src/config/env.js';
import { escapeHtml } from '../src/modules/invite/routes.js';
import { createChatTestApp, type ChatTestApp } from './chat-helpers.js';

let t: ChatTestApp;
let alice: { token: string; user: { id: string } };
let bob: { token: string; user: { id: string } };

beforeAll(async () => {
  t = await createChatTestApp({ webAppUrl: 'https://app.example.com/' });
  alice = await t.login('alice@example.com');
  bob = await t.login('bob@example.com');
});
afterAll(() => t.close());

describe('POST /devices', () => {
  const rows = (token: string) => t.db.select().from(devices).where(eq(devices.fcmToken, token));

  it('requires auth and validates the body', async () => {
    expect((await t.api(null).post('/devices', { fcmToken: 'x' })).status).toBe(401);
    expect((await t.api(alice.token).post('/devices', {})).status).toBe(400);
    expect((await t.api(alice.token).post('/devices', { fcmToken: '   ' })).status).toBe(400);
    expect((await t.api(alice.token).post('/devices', { fcmToken: 'x', platform: 'SYMBIAN' })).status).toBe(400);
  });

  it('registers (platform defaults to ANDROID) and is an idempotent upsert', async () => {
    const first = await t.api(alice.token).post('/devices', { fcmToken: 'tok-1' });
    expect(first.status).toBe(204);
    expect(await rows('tok-1')).toMatchObject([{ userId: alice.user.id, platform: 'ANDROID' }]);

    t.advance(60_000);
    expect((await t.api(alice.token).post('/devices', { fcmToken: 'tok-1', platform: 'WEB' })).status).toBe(204);
    const after = await rows('tok-1');
    expect(after).toHaveLength(1);
    expect(after[0]).toMatchObject({ platform: 'WEB' });
    expect(after[0]!.updatedAt.getTime()).toBeGreaterThan(after[0]!.createdAt.getTime());
  });

  it('moves a token to the user who registers it last', async () => {
    await t.api(alice.token).post('/devices', { fcmToken: 'shared' });
    await t.api(bob.token).post('/devices', { fcmToken: 'shared', platform: 'IOS' });
    expect(await rows('shared')).toMatchObject([{ userId: bob.user.id, platform: 'IOS' }]);
  });
});

describe('GET /join/:code', () => {
  let code: string;

  beforeAll(async () => {
    const g = await t.api(alice.token).post('/groups', { name: `<b>"Tom" & 'Jerry'</b>`, gameIds: ['wordle'] });
    code = g.body.inviteCode;
    await t.api(bob.token).post('/groups/join', { inviteCode: code });
  });

  it('renders og tags with the escaped group name and member count, and nothing else', async () => {
    const res = await t.api(null).get(`/join/${code}`);
    expect(res.status).toBe(200);
    expect(String(res.headers['content-type'])).toContain('text/html');
    const html = res.body as string;
    expect(html).toContain('<meta property="og:title" content="Join &lt;b&gt;&quot;Tom&quot; &amp; &#39;Jerry&#39;&lt;/b&gt; on Bro vs Bro">');
    expect(html).toContain('<meta property="og:description" content="2 members.');
    expect(html).not.toContain('<b>');
    expect(html).not.toContain('alice');
    expect(html).not.toContain('bob');
    expect(html).toContain(`href="brovsbro://join/${code}"`);
    expect(html).toContain(`href="https://app.example.com/join/${code}"`);
    expect(String(res.headers['content-security-policy'])).toContain("default-src 'none'");
  });

  it('matches codes like the join endpoint (case, spaces, dashes)', async () => {
    const messy = `${code.slice(0, 4).toLowerCase()}-${code.slice(4)}`;
    const res = await t.api(null).get(`/join/${messy}`);
    expect(res.status).toBe(200);
    expect(res.body).toContain(`brovsbro://join/${code}`);
  });

  it('uses the singular for one member', async () => {
    const g = await t.api(bob.token).post('/groups', { name: 'Solo', gameIds: ['wordle'] });
    const res = await t.api(null).get(`/join/${g.body.inviteCode}`);
    expect(res.body).toContain('content="1 member.');
  });

  it('404 HTML for unknown or malformed codes, without echoing input', async () => {
    for (const bad of ['ZZZZZZZZ', 'x', encodeURIComponent('<script>alert(1)</script>')]) {
      const res = await t.api(null).get(`/join/${bad}`);
      expect(res.status).toBe(404);
      expect(String(res.headers['content-type'])).toContain('text/html');
      expect(res.body).toContain('Invite not found');
      expect(res.body).not.toContain('alert');
    }
  });
});

describe('helpers', () => {
  it('escapeHtml covers the five special characters', () => {
    expect(escapeHtml(`<>&"'`)).toBe('&lt;&gt;&amp;&quot;&#39;');
  });

  it('WEB_APP_URL must be an http(s) URL', () => {
    expect(loadEnv({ WEB_APP_URL: 'https://web.example.com' } as NodeJS.ProcessEnv).WEB_APP_URL).toBe(
      'https://web.example.com',
    );
    expect(() => loadEnv({ WEB_APP_URL: 'javascript:alert(1)' } as NodeJS.ProcessEnv)).toThrow();
    expect(() => loadEnv({ WEB_APP_URL: 'not a url' } as NodeJS.ProcessEnv)).toThrow();
  });
});
