import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { eq } from 'drizzle-orm';
import { chatMessages, groupGames, groupMembers, groups, results } from '../src/db/schema.js';
import { createChatTestApp, type ChatTestApp } from './chat-helpers.js';
import { HOUR, START, submit, wordleText } from './results-helpers.js';

let t: ChatTestApp;
const tok: Record<string, string> = {};
const id: Record<string, string> = {};

beforeAll(async () => {
  t = await createChatTestApp();
  for (const n of ['alice', 'bob', 'carol', 'dave']) {
    const l = await t.login(`${n}@example.com`);
    tok[n] = l.token;
    id[n] = l.user.id;
  }
});
afterAll(() => t.close());

/** alice creates, then the others join one minute apart in the order given. */
async function makeGroup(name: string, joiners: string[] = [], gameIds = ['wordle', 'noillirk']) {
  const g = (await t.api(tok.alice!).post('/groups', { name, gameIds })).body;
  for (const j of joiners) {
    t.advance(60_000);
    await t.api(tok[j]!).post('/groups/join', { inviteCode: g.inviteCode });
  }
  return g as { id: string; inviteCode: string };
}

describe('POST /groups/{id}/leave', () => {
  it('returns 204 and removes a plain member, keeping the creator and results', async () => {
    const g = await makeGroup('Plain leave', ['bob', 'carol']);
    expect((await submit(t.api(tok.bob!), 'wordle', wordleText(START))).body.accepted).toBe(true);

    const res = await t.api(tok.bob!).post(`/groups/${g.id}/leave`);
    expect(res.status).toBe(204);

    const detail = (await t.api(tok.alice!).get(`/groups/${g.id}`)).body;
    expect(detail.memberCount).toBe(2);
    expect(detail.createdBy).toBe(id.alice);
    expect(detail.members.map((m: { userId: string }) => m.userId)).toEqual([id.alice, id.carol]);
    expect((await t.api(tok.bob!).get('/groups')).body).toEqual([]);
    expect((await t.api(tok.bob!).get(`/groups/${g.id}`)).status).toBe(404);
    // Results survive leaving; bob is still on the global board.
    expect((await t.api(tok.bob!).get('/results/today')).body).toHaveLength(1);
    const board = (await t.api(tok.bob!).get('/leaderboards/players?period=all')).body;
    expect(board.me).not.toBeNull();
    // ...but no longer appears in the group's board.
    const gb = (await t.api(tok.alice!).get(`/groups/${g.id}/leaderboard?period=all`)).body;
    expect(gb.entries.map((e: { userId: string }) => e.userId)).not.toContain(id.bob);
  });

  it('answers 404 to non-members, a second leave, unknown groups; 401 and 400 as usual', async () => {
    const g = await makeGroup('Not yours', ['bob']);
    expect((await t.api(tok.carol!).post(`/groups/${g.id}/leave`)).status).toBe(404);
    expect((await t.api(tok.bob!).post(`/groups/${g.id}/leave`)).status).toBe(204);
    expect((await t.api(tok.bob!).post(`/groups/${g.id}/leave`)).status).toBe(404);
    expect((await t.api(tok.alice!).post('/groups/00000000-0000-4000-8000-000000000000/leave')).status).toBe(404);
    expect((await t.api(null).post(`/groups/${g.id}/leave`)).status).toBe(401);
    expect((await t.api(tok.alice!).post('/groups/nope/leave')).status).toBe(400);
    // The failed attempts did not disturb the group.
    expect((await t.api(tok.alice!).get(`/groups/${g.id}`)).body.memberCount).toBe(1);
  });

  it('hands the creator role to the earliest-joined remaining member', async () => {
    // Join order: carol, then bob, then dave (not alphabetical, not id order).
    const g = await makeGroup('Hand-off', ['carol', 'bob', 'dave']);
    expect((await t.api(tok.alice!).post(`/groups/${g.id}/leave`)).status).toBe(204);

    const detail = (await t.api(tok.carol!).get(`/groups/${g.id}`)).body;
    expect(detail.createdBy).toBe(id.carol);
    expect(detail.memberCount).toBe(3);
    expect(detail.members.map((m: { userId: string; isCreator: boolean }) => [m.userId, m.isCreator])).toEqual([
      [id.carol, true],
      [id.bob, false],
      [id.dave, false],
    ]);
    // The new creator can change settings; the old one cannot even see the group.
    expect((await t.api(tok.carol!).patch(`/groups/${g.id}`, { name: 'Carol runs it' })).status).toBe(200);
    expect((await t.api(tok.bob!).patch(`/groups/${g.id}`, { name: 'nope' })).status).toBe(403);
    expect((await t.api(tok.alice!).patch(`/groups/${g.id}`, { name: 'nope' })).status).toBe(404);
    // Hand-off chains.
    expect((await t.api(tok.carol!).post(`/groups/${g.id}/leave`)).status).toBe(204);
    expect((await t.api(tok.bob!).get(`/groups/${g.id}`)).body.createdBy).toBe(id.bob);
  });

  it('deletes the group when the last member leaves', async () => {
    const g = await makeGroup('Last one out', ['bob']);
    // Give the group some chat to cascade: alice finishes wordle, then posts in the group room.
    expect((await submit(t.api(tok.alice!), 'wordle', wordleText(START))).body.chatUnlocked).toBe(true);
    const posted = await t.api(tok.alice!).post(`/chat/wordle/group?groupId=${g.id}`, { text: 'gg' });
    expect(posted.status).toBe(201);

    expect((await t.api(tok.bob!).post(`/groups/${g.id}/leave`)).status).toBe(204);
    expect((await t.api(tok.alice!).get(`/groups/${g.id}`)).body.createdBy).toBe(id.alice);
    expect((await t.api(tok.alice!).post(`/groups/${g.id}/leave`)).status).toBe(204);

    expect((await t.api(tok.alice!).get(`/groups/${g.id}`)).status).toBe(404);
    expect((await t.api(tok.alice!).post('/groups/join', { inviteCode: g.inviteCode })).status).toBe(404);
    expect((await t.api(tok.alice!).get('/groups')).body.map((x: { id: string }) => x.id)).not.toContain(g.id);
    expect(await t.db.select().from(groups).where(eq(groups.id, g.id))).toEqual([]);
    expect(await t.db.select().from(groupMembers).where(eq(groupMembers.groupId, g.id))).toEqual([]);
    expect(await t.db.select().from(groupGames).where(eq(groupGames.groupId, g.id))).toEqual([]);
    expect(await t.db.select().from(chatMessages).where(eq(chatMessages.groupId, g.id))).toEqual([]);
    // Alice's result is untouched.
    expect((await t.db.select().from(results).where(eq(results.userId, id.alice!))).length).toBeGreaterThan(0);
  });

  it('lets a user rejoin after leaving', async () => {
    const g = await makeGroup('Boomerang', ['bob']);
    await t.api(tok.bob!).post(`/groups/${g.id}/leave`);
    const back = await t.api(tok.bob!).post('/groups/join', { inviteCode: g.inviteCode });
    expect(back.status).toBe(200);
    expect(back.body.memberCount).toBe(2);
  });
});

describe('GroupMember.doneToday', () => {
  const doneOf = async (token: string, groupId: string) =>
    Object.fromEntries(
      (await t.api(token).get(`/groups/${groupId}`)).body.members.map((m: { userId: string; doneToday: number }) => [
        m.userId,
        m.doneToday,
      ]),
    );

  it('is present everywhere members are returned, and 0 with no results', async () => {
    const created = await t.api(tok.dave!).post('/groups', { name: 'Zeroes', gameIds: ['wordle'] });
    expect(created.body.members[0].doneToday).toBe(0);
    const joined = await t.api(tok.carol!).post('/groups/join', { inviteCode: created.body.inviteCode });
    expect(joined.body.members.map((m: { doneToday: number }) => m.doneToday)).toEqual([0, 0]);
    const patched = await t.api(tok.dave!).patch(`/groups/${created.body.id}`, { name: 'Zeroes 2' });
    expect(patched.body.members.every((m: { doneToday: number }) => m.doneToday === 0)).toBe(true);
  });

  it('counts the group games each member finished, ignoring games outside the group', async () => {
    const g = await makeGroup('Counting', ['bob'], ['wordle', 'noillirk', 'globle']);
    await submit(t.api(tok.alice!), 'wordle', wordleText(START));
    await submit(t.api(tok.alice!), 'noillirk', 'solved it', { source: 'PASTE' });
    await submit(t.api(tok.bob!), 'wordle', wordleText(START));
    await submit(t.api(tok.bob!), 'connections', 'whatever', { source: 'MANUAL' }); // not a group game
    expect(await doneOf(tok.alice!, g.id)).toEqual({ [id.alice!]: 2, [id.bob!]: 1 });

    // A manual (placeholder) result counts, as it does for chat unlock.
    await submit(t.api(tok.bob!), 'globle', '', { source: 'MANUAL' });
    expect((await doneOf(tok.alice!, g.id))[id.bob!]).toBe(2);
  });

  it("uses each member's own game-day and timezone", async () => {
    // Clock is 12:00Z on 2026-12-11 plus a few minutes advanced by earlier tests.
    const g = await makeGroup('Zones', ['bob'], ['wordle']);
    // UTC+14: it is already 2026-12-12 for bob.
    expect((await t.api(tok.bob!).patch('/me', { timezone: 'Pacific/Kiritimati' })).status).toBe(200);

    await submit(t.api(tok.alice!), 'wordle', wordleText(START));
    // Bob's puzzle for 12-11 is yesterday for him: accepted, but not "today".
    expect((await submit(t.api(tok.bob!), 'wordle', wordleText(START))).body.accepted).toBe(true);
    expect(await doneOf(tok.alice!, g.id)).toEqual({ [id.alice!]: 1, [id.bob!]: 0 });

    expect((await submit(t.api(tok.bob!), 'wordle', wordleText('2026-12-12'))).body.accepted).toBe(true);
    expect((await doneOf(tok.alice!, g.id))[id.bob!]).toBe(1);

    // Rolling the clock to the next UTC day resets alice (her day moved on).
    t.advance(24 * HOUR);
    expect((await doneOf(tok.alice!, g.id))[id.alice!]).toBe(0);
  });
});
