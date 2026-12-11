import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createChatTestApp, TestSocket, type ChatTestApp } from './chat-helpers.js';

let t: ChatTestApp;
let url: string;
let alice: { token: string; user: { id: string } };
let bob: { token: string; user: { id: string } };
let carol: { token: string; user: { id: string } };
let groupId: string;
const sockets: TestSocket[] = [];

/** Opens a socket and (by default) authenticates it, waiting for `ready`. */
async function connect(token: string | null = null, headers: Record<string, string> = {}) {
  const s = new TestSocket(url, headers);
  sockets.push(s);
  await s.open();
  if (token) {
    s.send({ type: 'auth', token });
    await s.type('ready');
  }
  return s;
}

beforeAll(async () => {
  t = await createChatTestApp({ chat: { realtime: { authTimeoutMs: 150, idleTimeoutMs: 400 } } });
  url = await t.listen();
  alice = await t.login('alice@example.com');
  bob = await t.login('bob@example.com');
  carol = await t.login('carol@example.com');
  const g = await t.api(alice.token).post('/groups', { name: 'Crew', gameIds: ['wordle'] });
  groupId = g.body.id;
  await t.api(bob.token).post('/groups/join', { inviteCode: g.body.inviteCode });
  for (const u of [alice, bob, carol]) await t.seedResult(u.user.id, 'wordle');
});
afterAll(async () => {
  for (const s of sockets) s.close();
  await t.close();
});

describe('handshake', () => {
  it('auth frame then ready with the user id', async () => {
    const s = await connect();
    s.send({ type: 'auth', token: alice.token });
    expect(await s.type('ready')).toEqual({ type: 'ready', userId: alice.user.id });
  });

  it('bad token: error UNAUTHORIZED and close 4401', async () => {
    const s = await connect();
    s.send({ type: 'auth', token: 'nope' });
    const err = await s.type('error');
    expect(err.error.code).toBe('UNAUTHORIZED');
    expect((await s.closed).code).toBe(4401);
  });

  it('subscribing before auth is refused and closes', async () => {
    const s = await connect();
    s.send({ type: 'subscribe', gameId: 'wordle', scope: 'global' });
    expect((await s.type('error')).error.code).toBe('UNAUTHORIZED');
    expect((await s.closed).code).toBe(4401);
  });

  it('closes sockets that never authenticate', async () => {
    const s = await connect();
    expect((await s.type('error')).error.code).toBe('UNAUTHORIZED');
    expect((await s.closed).code).toBe(4401);
  });

  it('accepts a bearer header on the upgrade request instead of an auth frame', async () => {
    const s = new TestSocket(url, { authorization: `Bearer ${bob.token}` });
    sockets.push(s);
    expect(await s.type('ready')).toMatchObject({ userId: bob.user.id });
  });

  it('closes idle sockets but ping keeps them alive', async () => {
    const idle = await connect(alice.token);
    const alive = await connect(alice.token);
    const keep = setInterval(() => alive.send({ type: 'ping' }), 100);
    expect((await idle.closed).code).toBe(4408);
    await alive.waitFor((f) => f.type === 'pong');
    expect(alive.ws.readyState).toBe(alive.ws.OPEN);
    clearInterval(keep);
  });

  it('tolerates bad frames without dropping the socket', async () => {
    const s = await connect(alice.token);
    const keep = setInterval(() => s.send({ type: 'ping' }), 100);
    s.send('not json');
    expect((await s.type('error')).error.code).toBe('VALIDATION_ERROR');
    s.send({ type: 'subscribe', ref: 'r1', gameId: 'wordle', scope: 'group' });
    const e = await s.waitFor((f) => f.type === 'error' && f.ref === 'r1');
    expect(e.error.code).toBe('VALIDATION_ERROR');
    s.send({ type: 'teleport' });
    await s.waitFor((f) => f.type === 'error' && f.error.message.includes('type'));
    expect(s.ws.readyState).toBe(s.ws.OPEN);
    clearInterval(keep);
  });
});

describe('subscriptions', () => {
  it('requires the unlock rule, membership and the group-plays-game rule', async () => {
    const dave = await t.login('dave@example.com');
    const s = await connect(dave.token);
    const keep = setInterval(() => s.send({ type: 'ping' }), 100);
    s.send({ type: 'subscribe', ref: 'a', gameId: 'wordle', scope: 'global' });
    expect((await s.waitFor((f) => f.ref === 'a')).error.code).toBe('CHAT_LOCKED');
    s.send({ type: 'subscribe', ref: 'b', gameId: 'wordle', scope: 'group', groupId });
    expect((await s.waitFor((f) => f.ref === 'b')).error.code).toBe('FORBIDDEN');
    s.send({ type: 'subscribe', ref: 'c', gameId: 'chess', scope: 'global' });
    expect((await s.waitFor((f) => f.ref === 'c')).error.code).toBe('NOT_FOUND');
    clearInterval(keep);
  });

  it('delivers REST-posted messages to the right rooms only', async () => {
    const a = await connect(alice.token);
    const b = await connect(bob.token);
    const c = await connect(carol.token);
    const keep = setInterval(() => [a, b, c].forEach((s) => s.send({ type: 'ping' })), 100);

    a.send({ type: 'subscribe', ref: 'g', gameId: 'wordle', scope: 'group', groupId });
    expect(await a.waitFor((f) => f.ref === 'g')).toEqual({
      type: 'subscribed',
      ref: 'g',
      gameId: 'wordle',
      scope: 'group',
      groupId,
    });
    b.send({ type: 'subscribe', gameId: 'wordle', scope: 'group', groupId });
    b.send({ type: 'subscribe', gameId: 'wordle', scope: 'global' });
    c.send({ type: 'subscribe', gameId: 'wordle', scope: 'global' });
    await Promise.all([
      b.waitFor((f) => f.type === 'subscribed' && f.scope === 'group'),
      b.waitFor((f) => f.type === 'subscribed' && f.scope === 'global'),
      c.type('subscribed'),
    ]);

    const g = await t.api(alice.token).post(`/chat/wordle/group?groupId=${groupId}`, { text: 'group hi' });
    expect(g.status).toBe(201);
    t.advance(11_000);
    const gl = await t.api(alice.token).post('/chat/wordle/global', { text: 'global hi' });

    const gotA = await a.waitFor((f) => f.type === 'message');
    expect(gotA.message).toEqual(g.body); // the sender gets its own message back too
    expect((await b.waitFor((f) => f.type === 'message' && f.message.scope === 'group')).message.text).toBe('group hi');
    expect((await b.waitFor((f) => f.type === 'message' && f.message.scope === 'global')).message).toEqual(gl.body);
    expect((await c.type('message')).message.text).toBe('global hi');
    // carol is not in the group and never saw the group message; a is not on global
    expect(c.frames.filter((f) => f.type === 'message')).toHaveLength(1);
    expect(a.frames.filter((f) => f.type === 'message')).toHaveLength(1);
    clearInterval(keep);
  });

  it('unsubscribe stops delivery and re-subscribing is idempotent', async () => {
    const c = await connect(carol.token);
    const keep = setInterval(() => c.send({ type: 'ping' }), 100);
    c.send({ type: 'subscribe', gameId: 'wordle', scope: 'global' });
    c.send({ type: 'subscribe', gameId: 'wordle', scope: 'global' });
    await c.waitFor((f) => f.type === 'subscribed');
    c.send({ type: 'unsubscribe', gameId: 'wordle', scope: 'global' });
    await c.type('unsubscribed');
    t.advance(11_000);
    await t.api(alice.token).post('/chat/wordle/global', { text: 'unheard' });
    c.send({ type: 'ping' });
    await c.waitFor((f) => f.type === 'pong');
    expect(c.frames.some((f) => f.type === 'message')).toBe(false);
    clearInterval(keep);
  });

  it('removes pubsub handlers when a socket closes', async () => {
    const fresh = await t.login('zed@example.com');
    const g = await t.api(fresh.token).post('/groups', { name: 'Solo', gameIds: ['wordle'] });
    await t.seedResult(fresh.user.id, 'wordle');
    const channel = `room:wordle:group:${g.body.id}`;
    const pubsub = t.app.chat.pubsub as unknown as { handlerCount(c: string): number };

    const s = await connect(fresh.token);
    s.send({ type: 'subscribe', gameId: 'wordle', scope: 'group', groupId: g.body.id });
    await s.type('subscribed');
    expect(pubsub.handlerCount(channel)).toBe(1);
    expect(pubsub.handlerCount(`user:${fresh.user.id}`)).toBe(1);
    s.close();
    await s.closed;
    await new Promise((r) => setTimeout(r, 50));
    expect(pubsub.handlerCount(channel)).toBe(0);
    expect(pubsub.handlerCount(`user:${fresh.user.id}`)).toBe(0);
  });
});

describe('chat_unlocked', () => {
  it('app.chat.notifyChatUnlocked pushes to every socket of that user only', async () => {
    const a1 = await connect(alice.token);
    const a2 = await connect(alice.token);
    const b = await connect(bob.token);
    const keep = setInterval(() => [a1, a2, b].forEach((s) => s.send({ type: 'ping' })), 100);

    await t.app.chat.notifyChatUnlocked(alice.user.id, 'globle');
    expect(await a1.type('chat_unlocked')).toEqual({ type: 'chat_unlocked', gameId: 'globle' });
    expect(await a2.type('chat_unlocked')).toEqual({ type: 'chat_unlocked', gameId: 'globle' });
    b.send({ type: 'ping' });
    await b.type('pong');
    expect(b.frames.some((f) => f.type === 'chat_unlocked')).toBe(false);
    clearInterval(keep);
  });
});
