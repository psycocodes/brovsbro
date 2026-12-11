import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { CHAT_RATE_LIMIT, MAX_MESSAGE_LENGTH } from '../src/modules/chat/service.js';
import { hasCompletedToday } from '../src/modules/chat/unlock.js';
import { createChatTestApp, type ChatTestApp } from './chat-helpers.js';

let t: ChatTestApp;
let alice: { token: string; user: { id: string } };
let bob: { token: string; user: { id: string } };
let carol: { token: string; user: { id: string } };
let groupId: string;

const ctx = () => ({ db: t.db, now: () => new Date(Date.parse('2026-12-11T12:00:00Z')) }) as never;

beforeAll(async () => {
  t = await createChatTestApp();
  alice = await t.login('alice@example.com');
  bob = await t.login('bob@example.com');
  carol = await t.login('carol@example.com');
  const g = await t.api(alice.token).post('/groups', { name: 'Hostel', gameIds: ['wordle', 'globle'] });
  groupId = g.body.id;
  await t.api(bob.token).post('/groups/join', { inviteCode: g.body.inviteCode });
  // alice, bob and carol have finished wordle; only alice has finished globle.
  for (const u of [alice, bob, carol]) await t.seedResult(u.user.id, 'wordle');
  await t.seedResult(alice.user.id, 'globle');
});
afterAll(() => t.close());

const room = (game: string, scope: string, gid?: string) =>
  `/chat/${game}/${scope}${gid ? `?groupId=${gid}` : ''}`;

describe('unlock rule', () => {
  it('hasCompletedToday: recorded results only, current game-day only', async () => {
    const dave = await t.login('dave@example.com');
    expect(await hasCompletedToday(ctx(), dave.user.id, 'wordle')).toBe(false);
    await t.seedResult(dave.user.id, 'wordle', { submittedAt: new Date('2026-12-10T23:59:00Z') });
    expect(await hasCompletedToday(ctx(), dave.user.id, 'wordle')).toBe(false);
    // Unparseable text and MANUAL unlock too (UNPARSEABLE_COUNTS_AS_DONE, the friend-trust default).
    await t.seedResult(dave.user.id, 'wordle', { status: 'UNPARSEABLE' });
    expect(await hasCompletedToday(ctx(), dave.user.id, 'wordle')).toBe(true);
    expect(await hasCompletedToday(ctx(), dave.user.id, 'globle')).toBe(false);
    await t.seedResult(dave.user.id, 'globle', { status: 'MANUAL' });
    expect(await hasCompletedToday(ctx(), dave.user.id, 'globle')).toBe(true);
  });

  it('returns 403 CHAT_LOCKED for read and write when the game is not finished', async () => {
    const eve = await t.login('eve@example.com');
    const read = await t.api(eve.token).get(room('wordle', 'global'));
    expect(read.status).toBe(403);
    expect(read.body.error.code).toBe('CHAT_LOCKED');
    const write = await t.api(eve.token).post(room('wordle', 'global'), { text: 'hi' });
    expect(write.status).toBe(403);
    expect(write.body.error.code).toBe('CHAT_LOCKED');
  });

  it('is per game: bob finished wordle but not globle', async () => {
    const res = await t.api(bob.token).get(room('globle', 'group', groupId));
    expect(res.status).toBe(403);
    expect(res.body.error.code).toBe('CHAT_LOCKED');
  });
});

describe('request validation and access', () => {
  it('requires auth', async () => {
    expect((await t.api(null).get(room('wordle', 'global'))).status).toBe(401);
    expect((await t.api(null).post(room('wordle', 'global'), { text: 'x' })).status).toBe(401);
  });

  it('rejects bad scope, missing/extra groupId, bad cursor and limit', async () => {
    const api = t.api(alice.token);
    expect((await api.get('/chat/wordle/everyone')).status).toBe(400);
    expect((await api.get(room('wordle', 'group'))).status).toBe(400);
    expect((await api.get(room('wordle', 'group', 'not-a-uuid'))).status).toBe(400);
    expect((await api.get(room('wordle', 'global', groupId))).status).toBe(400);
    expect((await api.get(`${room('wordle', 'global')}?before=abc`)).status).toBe(400);
    expect((await api.get(`${room('wordle', 'global')}?limit=0`)).status).toBe(400);
    expect((await api.get(`${room('wordle', 'global')}?limit=101`)).status).toBe(400);
  });

  it('404 for unknown games', async () => {
    expect((await t.api(alice.token).get(room('chess', 'global'))).status).toBe(404);
  });

  it('group scope: non-members and unknown groups get 403 FORBIDDEN', async () => {
    const res = await t.api(carol.token).get(room('wordle', 'group', groupId));
    expect(res.status).toBe(403);
    expect(res.body.error.code).toBe('FORBIDDEN');
    const ghost = await t.api(carol.token).post(room('wordle', 'group', crypto.randomUUID()), { text: 'x' });
    expect(ghost.status).toBe(403);
    expect(ghost.body.error.code).toBe('FORBIDDEN');
  });

  it("group scope: the game must be in the group's games", async () => {
    await t.seedResult(alice.user.id, 'connections');
    const res = await t.api(alice.token).get(room('connections', 'group', groupId));
    expect(res.status).toBe(404);
  });
});

describe('posting', () => {
  it('stores trimmed text and returns the ChatMessage shape', async () => {
    const res = await t.api(alice.token).post(room('wordle', 'group', groupId), { text: '  hello bros  ' });
    expect(res.status).toBe(201);
    expect(res.body).toMatchObject({
      gameId: 'wordle',
      scope: 'group',
      groupId,
      userId: alice.user.id,
      displayName: 'alice',
      text: 'hello bros',
      createdAt: '2026-12-11T12:00:00.000Z',
    });
    expect(res.body.id).toMatch(/^\d+$/);
    t.advance(CHAT_RATE_LIMIT.windowMs + 1);
  });

  it('rejects blank, whitespace-only, over-long and unknown-field bodies', async () => {
    const api = t.api(alice.token);
    const url = room('wordle', 'global');
    expect((await api.post(url, { text: '' })).status).toBe(400);
    expect((await api.post(url, { text: '   \n ' })).status).toBe(400);
    expect((await api.post(url, { text: 'x'.repeat(MAX_MESSAGE_LENGTH + 1) })).status).toBe(400);
    expect((await api.post(url, {})).status).toBe(400);
    expect((await api.post(url, { text: 5 })).status).toBe(400);
    const ok = await api.post(url, { text: 'x'.repeat(MAX_MESSAGE_LENGTH) });
    expect(ok.status).toBe(201);
    t.advance(CHAT_RATE_LIMIT.windowMs + 1);
  });

  it('rate limits per user with Retry-After, and recovers after the window', async () => {
    const api = t.api(carol.token);
    const url = room('wordle', 'global');
    for (let i = 0; i < CHAT_RATE_LIMIT.max; i++) {
      expect((await api.post(url, { text: `m${i}` })).status).toBe(201);
    }
    const limited = await api.post(url, { text: 'too many' });
    expect(limited.status).toBe(429);
    expect(limited.body.error.code).toBe('RATE_LIMITED');
    expect(Number(limited.headers['retry-after'])).toBeGreaterThan(0);
    // another user is unaffected
    expect((await t.api(bob.token).post(url, { text: 'fine' })).status).toBe(201);
    t.advance(CHAT_RATE_LIMIT.windowMs + 1);
    expect((await api.post(url, { text: 'back' })).status).toBe(201);
    t.advance(CHAT_RATE_LIMIT.windowMs + 1);
  });
});

describe('history', () => {
  it('keeps group and global rooms separate, per game', async () => {
    const group = await t.api(bob.token).get(room('wordle', 'group', groupId));
    expect(group.status).toBe(200);
    expect(group.body.messages.map((m: { text: string }) => m.text)).toEqual(['hello bros']);
    const global = await t.api(bob.token).get(room('wordle', 'global'));
    expect(global.body.messages.every((m: { scope: string }) => m.scope === 'global')).toBe(true);
    expect(global.body.messages.some((m: { text: string }) => m.text === 'hello bros')).toBe(false);
    const other = await t.api(alice.token).get(room('globle', 'global'));
    expect(other.body).toEqual({ messages: [], nextBefore: null });
  });

  it('pages newest-first with an opaque before cursor', async () => {
    const api = t.api(alice.token);
    const url = room('globle', 'global');
    for (let i = 1; i <= 7; i++) {
      expect((await api.post(url, { text: `msg ${i}` })).status).toBe(201);
      if (i % 5 === 0) t.advance(CHAT_RATE_LIMIT.windowMs + 1);
    }
    const p1 = await api.get(`${url}?limit=3`);
    expect(p1.body.messages.map((m: { text: string }) => m.text)).toEqual(['msg 7', 'msg 6', 'msg 5']);
    expect(p1.body.nextBefore).toBe(p1.body.messages[2].id);
    const p2 = await api.get(`${url}?limit=3&before=${p1.body.nextBefore}`);
    expect(p2.body.messages.map((m: { text: string }) => m.text)).toEqual(['msg 4', 'msg 3', 'msg 2']);
    const p3 = await api.get(`${url}?limit=3&before=${p2.body.nextBefore}`);
    expect(p3.body.messages.map((m: { text: string }) => m.text)).toEqual(['msg 1']);
    expect(p3.body.nextBefore).toBeNull();
    // exactly-full last page does not produce a dangling cursor
    const full = await api.get(`${url}?limit=7`);
    expect(full.body.messages).toHaveLength(7);
    expect(full.body.nextBefore).toBeNull();
  });

  it('rolls over with the day: yesterday is hidden and chat re-locks until a new result', async () => {
    t.setNow('2026-12-12T09:00:00Z');
    const locked = await t.api(alice.token).get(room('globle', 'global'));
    expect(locked.status).toBe(403);
    await t.seedResult(alice.user.id, 'globle');
    const fresh = await t.api(alice.token).get(room('globle', 'global'));
    expect(fresh.status).toBe(200);
    expect(fresh.body.messages).toEqual([]);
    t.setNow('2026-12-11T12:00:00Z');
  });
});
