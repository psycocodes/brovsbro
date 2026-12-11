import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createTestApp, type TestApp } from './helpers.js';

let t: TestApp;
let alice: string;
let bob: string;
let carol: string;

beforeAll(async () => {
  t = await createTestApp();
  alice = (await t.login('alice@example.com')).token;
  bob = (await t.login('bob@example.com')).token;
  carol = (await t.login('carol@example.com')).token;
});
afterAll(() => t.close());

describe('create', () => {
  it('creates a group with the creator as sole member and games in catalog order', async () => {
    const res = await t.api(alice).post('/groups', { name: ' Hostel 4B ', gameIds: ['globle', 'wordle', 'wordle'] });
    expect(res.status).toBe(201);
    expect(res.body).toMatchObject({
      name: 'Hostel 4B',
      memberCount: 1,
      gameIds: ['wordle', 'globle'],
      isClan: false,
    });
    expect(res.body.inviteCode).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect(res.body.members).toHaveLength(1);
    expect(res.body.members[0]).toMatchObject({ displayName: 'alice', isCreator: true });
    expect(res.body.createdBy).toBe(res.body.members[0].userId);
  });

  it('validates name and gameIds against the catalog', async () => {
    const api = t.api(alice);
    expect((await api.post('/groups', { name: 'x', gameIds: ['nope'] })).status).toBe(400);
    expect((await api.post('/groups', { name: 'x', gameIds: [] })).status).toBe(400);
    expect((await api.post('/groups', { name: '', gameIds: ['wordle'] })).status).toBe(400);
    const unknown = await api.post('/groups', { name: 'x', gameIds: ['wordle', 'chess'] });
    expect(unknown.body.error.message).toContain('chess');
  });

  it('requires auth', async () => {
    expect((await t.api(null).post('/groups', { name: 'x', gameIds: ['wordle'] })).status).toBe(401);
    expect((await t.api(null).get('/groups')).status).toBe(401);
  });
});

describe('join', () => {
  it('joins by invite code (case/space insensitive) and is idempotent', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Join me', gameIds: ['wordle'] })).body;
    const messy = ` ${g.inviteCode.slice(0, 4).toLowerCase()}-${g.inviteCode.slice(4)} `;

    const first = await t.api(bob).post('/groups/join', { inviteCode: messy });
    expect(first.status).toBe(200);
    expect(first.body.id).toBe(g.id);
    expect(first.body.memberCount).toBe(2);
    // Same-millisecond joins tie-break on a random user id, so compare as a set.
    expect(first.body.members.map((m: { displayName: string }) => m.displayName).sort()).toEqual(['alice', 'bob']);

    const again = await t.api(bob).post('/groups/join', { inviteCode: g.inviteCode });
    expect(again.status).toBe(200);
    expect(again.body.memberCount).toBe(2);
  });

  it('404s on an unknown invite code', async () => {
    const res = await t.api(bob).post('/groups/join', { inviteCode: 'ZZZZZZZZ' });
    expect(res.status).toBe(404);
    expect(res.body.error.code).toBe('NOT_FOUND');
  });
});

describe('list and detail', () => {
  it('lists only my groups, with counts', async () => {
    const dave = (await t.login('dave@example.com')).token;
    expect((await t.api(dave).get('/groups')).body).toEqual([]);

    const g = (await t.api(dave).post('/groups', { name: 'Solo', gameIds: ['wordle', 'connections'] })).body;
    await t.api(carol).post('/groups/join', { inviteCode: g.inviteCode });

    const mine = (await t.api(dave).get('/groups')).body;
    expect(mine).toEqual([
      { id: g.id, name: 'Solo', memberCount: 2, gameIds: ['wordle', 'connections'], isClan: false },
    ]);
  });

  it('detail is visible to members and hidden (404) from non-members', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Private', gameIds: ['wordle'] })).body;
    const member = await t.api(alice).get(`/groups/${g.id}`);
    expect(member.status).toBe(200);
    expect(member.body.inviteCode).toBe(g.inviteCode);

    const outsider = await t.api(carol).get(`/groups/${g.id}`);
    expect(outsider.status).toBe(404);
    expect((await t.api(alice).get('/groups/not-a-uuid')).status).toBe(400);
  });
});

describe('PATCH permissions', () => {
  it('creator can update name, isClan and gameIds', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Old', gameIds: ['wordle'] })).body;
    const res = await t.api(alice).patch(`/groups/${g.id}`, {
      name: 'New',
      isClan: true,
      gameIds: ['minellion', 'connections'],
    });
    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({ name: 'New', isClan: true, gameIds: ['connections', 'minellion'] });
    expect((await t.api(alice).get('/groups')).body.find((x: { id: string }) => x.id === g.id).isClan).toBe(true);
  });

  it('partial update leaves other fields alone', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Keep', gameIds: ['wordle', 'globle'] })).body;
    const res = await t.api(alice).patch(`/groups/${g.id}`, { isClan: true });
    expect(res.body).toMatchObject({ name: 'Keep', isClan: true, gameIds: ['wordle', 'globle'] });
  });

  it('a non-creator member gets 403', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Mine', gameIds: ['wordle'] })).body;
    await t.api(bob).post('/groups/join', { inviteCode: g.inviteCode });
    const res = await t.api(bob).patch(`/groups/${g.id}`, { isClan: true });
    expect(res.status).toBe(403);
    expect(res.body.error.code).toBe('FORBIDDEN');
    expect((await t.api(alice).get(`/groups/${g.id}`)).body.isClan).toBe(false);
  });

  it('a non-member gets 404', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Closed', gameIds: ['wordle'] })).body;
    expect((await t.api(carol).patch(`/groups/${g.id}`, { isClan: true })).status).toBe(404);
  });

  it('rejects empty patches and unknown games', async () => {
    const g = (await t.api(alice).post('/groups', { name: 'Edge', gameIds: ['wordle'] })).body;
    expect((await t.api(alice).patch(`/groups/${g.id}`, {})).status).toBe(400);
    expect((await t.api(alice).patch(`/groups/${g.id}`, { gameIds: ['nope'] })).status).toBe(400);
    expect((await t.api(alice).patch(`/groups/${g.id}`, { gameIds: [] })).status).toBe(400);
  });
});
