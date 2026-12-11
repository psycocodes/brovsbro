import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { createChatTestApp, type ChatTestApp } from './chat-helpers.js';
import { START, makeGroup, submit, wordleText } from './results-helpers.js';

// Friend-trust policy off for this file only: placeholders must not count anywhere.
vi.mock('../src/config/scoring.js', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../src/config/scoring.js')>()),
  UNPARSEABLE_COUNTS_AS_DONE: false,
}));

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

describe('UNPARSEABLE_COUNTS_AS_DONE = false in group views', () => {
  it('/today, doneToday, chat unlock and the group bonus all ignore placeholder rows', async () => {
    const gid = await makeGroup(t, tok.alice!, 'Strict', ['wordle'], [tok.bob!, tok.carol!]);
    await submit(t.api(tok.alice!), 'wordle', wordleText(START, 3));
    await submit(t.api(tok.bob!), 'wordle', wordleText(START, 4));
    // Rows left over from before the policy was switched off (the API would reject these now).
    await t.seedResult(id.carol!, 'wordle', { status: 'MANUAL' });

    const today = (await t.api(tok.carol!).get(`/groups/${gid}/today`)).body;
    expect(today).toEqual([{ gameId: 'wordle', done: false, membersDone: 2, membersTotal: 3, bonusActive: false }]);
    const aliceToday = (await t.api(tok.alice!).get(`/groups/${gid}/today`)).body;
    expect(aliceToday[0]).toMatchObject({ done: true, membersDone: 2 });

    const members = (await t.api(tok.alice!).get(`/groups/${gid}`)).body.members;
    const done = Object.fromEntries(members.map((m: { userId: string; doneToday: number }) => [m.userId, m.doneToday]));
    expect(done).toEqual({ [id.alice!]: 1, [id.bob!]: 1, [id.carol!]: 0 });

    // Same answer as chat unlock.
    expect((await t.api(tok.carol!).get(`/chat/wordle/global`)).status).toBe(403);
    expect((await t.api(tok.alice!).get(`/chat/wordle/global`)).status).toBe(200);

    // 2 of 3 is under the 75% threshold, so no bonus: group points equal base points.
    const board = (await t.api(tok.alice!).get(`/groups/${gid}/leaderboard?period=all`)).body;
    const global = (await t.api(tok.alice!).get('/leaderboards/players?period=all')).body;
    const mine = board.entries.find((e: { userId: string }) => e.userId === id.alice);
    expect(mine.points).toBeGreaterThan(0);
    expect(mine.points).toBe(global.me.points);
  });
});
