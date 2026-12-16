import { generateKeyPair, SignJWT, type CryptoKey } from 'jose';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { loadEnv } from '../src/config/env.js';
import { GOOGLE_ISSUERS, InvalidGoogleTokenError, JoseGoogleVerifier } from '../src/modules/auth/google.js';
import { createTestApp, FakeGoogleVerifier, type TestApp } from './helpers.js';

describe('POST /auth/google', () => {
  let t: TestApp;
  let google: FakeGoogleVerifier;
  beforeAll(async () => {
    t = await createTestApp();
    google = t.google as FakeGoogleVerifier;
  });
  afterAll(() => t.close());

  it('creates the user on first login and returns the same shape as /auth/verify', async () => {
    google.tokens.set('tok-ada', { email: 'ada.g@example.com', displayName: 'Ada' });
    const res = await t.api(null).post('/auth/google', { idToken: 'tok-ada' });
    expect(res.status).toBe(200);
    expect(Object.keys(res.body).sort()).toEqual(['token', 'user']);
    expect(res.body.token).toMatch(/^bvb_/);
    expect(res.body.user).toMatchObject({
      email: 'ada.g@example.com',
      displayName: 'Ada',
      streakDays: 0,
      totalPoints: 0,
      timezone: null,
    });
    const me = await t.api(res.body.token).get('/me');
    expect(me.status).toBe(200);
    expect(me.body.id).toBe(res.body.user.id);
  });

  it('is the same user as the email-code login for that address, and never renames them', async () => {
    const viaCode = await t.login('Same@Example.com');
    await t.api(viaCode.token).patch('/me', { displayName: 'Chosen' });

    google.tokens.set('tok-same', { email: 'same@example.com', displayName: 'Google Name' });
    const viaGoogle = await t.api(null).post('/auth/google', { idToken: 'tok-same' });
    expect(viaGoogle.status).toBe(200);
    expect(viaGoogle.body.user.id).toBe(viaCode.user.id);
    expect(viaGoogle.body.user.displayName).toBe('Chosen');
    expect(viaGoogle.body.token).not.toBe(viaCode.token);

    // And the other way round: a Google-created account is reachable by email code.
    google.tokens.set('tok-g-first', { email: 'gfirst@example.com', displayName: 'Gee' });
    const first = await t.api(null).post('/auth/google', { idToken: 'tok-g-first' });
    const byCode = await t.login('gfirst@example.com');
    expect(byCode.user.id).toBe(first.body.user.id);
    expect(byCode.user.displayName).toBe('Gee');
  });

  it('repeat Google logins reuse the user and open fresh sessions', async () => {
    google.tokens.set('tok-rep', { email: 'rep@example.com', displayName: 'Rep' });
    const a = await t.api(null).post('/auth/google', { idToken: 'tok-rep' });
    const b = await t.api(null).post('/auth/google', { idToken: 'tok-rep' });
    expect(b.body.user.id).toBe(a.body.user.id);
    expect(b.body.token).not.toBe(a.body.token);
    expect((await t.api(a.body.token).get('/me')).status).toBe(200);
  });

  it('falls back to the default name when the token has none or it breaks the name rules', async () => {
    google.tokens.set('tok-none', { email: 'nameless@example.com', displayName: null });
    expect((await t.api(null).post('/auth/google', { idToken: 'tok-none' })).body.user.displayName).toBe('nameless');

    google.tokens.set('tok-long', { email: 'longname@example.com', displayName: 'x'.repeat(41) });
    expect((await t.api(null).post('/auth/google', { idToken: 'tok-long' })).body.user.displayName).toBe('longname');

    google.tokens.set('tok-blank', { email: 'blank@example.com', displayName: '   ' });
    expect((await t.api(null).post('/auth/google', { idToken: 'tok-blank' })).body.user.displayName).toBe('blank');

    google.tokens.set('tok-trim', { email: 'trim@example.com', displayName: '  Trim Me  ' });
    expect((await t.api(null).post('/auth/google', { idToken: 'tok-trim' })).body.user.displayName).toBe('Trim Me');
  });

  it('rejects an invalid token with 401 INVALID_GOOGLE_TOKEN and no detail', async () => {
    const res = await t.api(null).post('/auth/google', { idToken: 'forged' });
    expect(res.status).toBe(401);
    expect(res.body).toEqual({ error: { code: 'INVALID_GOOGLE_TOKEN', message: 'Invalid Google ID token' } });
  });

  it('rejects a missing or malformed body with 400', async () => {
    for (const body of [{}, { idToken: '' }, { idToken: 42 }, { idToken: 'x'.repeat(9000) }]) {
      const res = await t.api(null).post('/auth/google', body);
      expect(res.status, JSON.stringify(body).slice(0, 40)).toBe(400);
      expect(res.body.error.code).toBe('VALIDATION_ERROR');
    }
  });

  it('keeps the email-code endpoints working', async () => {
    const a = await t.login('codes-still-work@example.com');
    expect((await t.api(a.token).get('/me')).status).toBe(200);
  });

  it('does not put the token in any error response', async () => {
    const secret = 'eyJhbGciOiJSUzI1NiJ9.super-secret-payload.sig';
    const res = await t.app.inject({ method: 'POST', url: '/auth/google', payload: { idToken: secret } });
    expect(res.body).not.toContain('super-secret-payload');
  });
});

describe('POST /auth/google without GOOGLE_CLIENT_IDS', () => {
  let t: TestApp;
  beforeAll(async () => {
    t = await createTestApp({ google: null });
  });
  afterAll(() => t.close());

  it('answers 503 GOOGLE_NOT_CONFIGURED, even for a malformed body, and the rest of the API works', async () => {
    for (const body of [{ idToken: 'anything' }, {}]) {
      const res = await t.api(null).post('/auth/google', body);
      expect(res.status).toBe(503);
      expect(res.body.error.code).toBe('GOOGLE_NOT_CONFIGURED');
    }
    expect((await t.login('still@example.com')).user.email).toBe('still@example.com');
  });
});

describe('GOOGLE_CLIENT_IDS env', () => {
  it('is empty when unset and splits a comma-separated list', () => {
    expect(loadEnv({}).GOOGLE_CLIENT_IDS).toEqual([]);
    expect(loadEnv({ GOOGLE_CLIENT_IDS: ' a.apps.googleusercontent.com , ,b.apps.googleusercontent.com,' }).GOOGLE_CLIENT_IDS).toEqual([
      'a.apps.googleusercontent.com',
      'b.apps.googleusercontent.com',
    ]);
  });
});

// The real verifier, with a locally generated key instead of Google's JWKS (no network).
describe('JoseGoogleVerifier', () => {
  const CLIENT = 'web-client.apps.googleusercontent.com';
  const NOW = new Date('2026-12-16T12:00:00Z');
  const nowSec = Math.floor(NOW.getTime() / 1000);
  let priv: CryptoKey;
  let otherPriv: CryptoKey;
  let verifier: JoseGoogleVerifier;

  beforeAll(async () => {
    const pair = await generateKeyPair('RS256');
    priv = pair.privateKey;
    otherPriv = (await generateKeyPair('RS256')).privateKey;
    verifier = new JoseGoogleVerifier({
      clientIds: [CLIENT, 'android-client.apps.googleusercontent.com'],
      keys: async () => pair.publicKey,
      now: () => NOW,
    });
  });

  async function sign(
    claims: Record<string, unknown> = {},
    o: { key?: CryptoKey; iss?: string; aud?: string; exp?: number; alg?: string } = {},
  ): Promise<string> {
    return new SignJWT({ email: 'Ada@Example.com', email_verified: true, given_name: 'Ada', ...claims })
      .setProtectedHeader({ alg: o.alg ?? 'RS256', kid: 'k1' })
      .setIssuer(o.iss ?? 'https://accounts.google.com')
      .setAudience(o.aud ?? CLIENT)
      .setSubject('1234567890')
      .setIssuedAt(nowSec - 60)
      .setExpirationTime(o.exp ?? nowSec + 3600)
      .sign(o.key ?? priv);
  }

  it('accepts a valid token and lowercases the email', async () => {
    expect(await verifier.verifyIdToken(await sign())).toEqual({ email: 'ada@example.com', displayName: 'Ada' });
  });

  it('accepts both Google issuer spellings and any configured audience', async () => {
    for (const iss of GOOGLE_ISSUERS) await verifier.verifyIdToken(await sign({}, { iss }));
    await verifier.verifyIdToken(await sign({}, { aud: 'android-client.apps.googleusercontent.com' }));
  });

  it('prefers given_name, then name, then null', async () => {
    expect((await verifier.verifyIdToken(await sign({ given_name: undefined, name: 'Ada Lovelace' }))).displayName).toBe('Ada Lovelace');
    expect((await verifier.verifyIdToken(await sign({ given_name: undefined }))).displayName).toBeNull();
  });

  it.each([
    ['signed with another key', () => sign({}, { key: otherPriv })],
    ['wrong issuer', () => sign({}, { iss: 'https://evil.example.com' })],
    ['wrong audience', () => sign({}, { aud: 'someone-elses-client' })],
    ['expired', () => sign({}, { exp: nowSec - 10 })],
    ['email not verified', () => sign({ email_verified: false })],
    ['email_verified as a string', () => sign({ email_verified: 'true' })],
    ['email_verified missing', () => sign({ email_verified: undefined })],
    ['email missing', () => sign({ email: undefined })],
    ['not a JWT', async () => 'not-a-jwt'],
    ['empty-ish', async () => 'a.b.c'],
  ])('rejects: %s', async (_name, make) => {
    await expect(verifier.verifyIdToken(await make())).rejects.toBeInstanceOf(InvalidGoogleTokenError);
  });

  it('rejects an unsigned (alg none) token', async () => {
    const b64 = (o: object) => Buffer.from(JSON.stringify(o)).toString('base64url');
    const token = `${b64({ alg: 'none' })}.${b64({ iss: GOOGLE_ISSUERS[1], aud: CLIENT, sub: '1', exp: nowSec + 3600, email: 'a@b.co', email_verified: true })}.`;
    await expect(verifier.verifyIdToken(token)).rejects.toBeInstanceOf(InvalidGoogleTokenError);
  });

  it('rejects a token with no exp', async () => {
    const t = await new SignJWT({ email: 'a@b.co', email_verified: true })
      .setProtectedHeader({ alg: 'RS256' })
      .setIssuer(GOOGLE_ISSUERS[1]!)
      .setAudience(CLIENT)
      .setSubject('1')
      .sign(priv);
    await expect(verifier.verifyIdToken(t)).rejects.toBeInstanceOf(InvalidGoogleTokenError);
  });

  it('refuses to be built with no client ids', () => {
    expect(() => new JoseGoogleVerifier({ clientIds: [] })).toThrow();
  });
});
