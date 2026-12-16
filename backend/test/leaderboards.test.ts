import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createTestApp, type TestApp } from './helpers.js';
import { DAY, START, connectionsText, makeGroup, submit, wordleText } from './results-helpers.js';

let t: TestApp;
const tok: Record<string, string> = {};
const id: Record<string, string> = {};
let G: string; // 4 members a-d, wordle + connections, clan
let H: string; // 2 members a, e, wordle, not a clan
let K: string; // 2 members e, f, wordle, clan

const api = (n: string) => t.api(tok[n]!);
const play = (n: string, game: string, text: string) => submit(api(n), game, text);

beforeAll(async () => {
  t = await createTestApp();
  for (const n of ['a', 'b', 'c', 'd', 'e', 'f', 'out']) {
    const u = await t.login(`${n}@example.com`);
    tok[n] = u.token;
    id[n] = u.user.id;
  }
  G = await makeGroup(t, tok.a!, 'Gamma', ['wordle', 'connections'], [tok.b!, tok.c!, tok.d!], { isClan: true });
  H = await makeGroup(t, tok.a!, 'Duo', ['wordle'], [tok.e!]);
  K = await makeGroup(t, tok.e!, 'Kappa', ['wordle'], [tok.f!], { isClan: true });
});
afterAll(() => t.close());

describe('auth and validation', () => {
  it('requires auth, membership and a valid period', async () => {
    expect((await t.api(null).get(`/groups/${G}/today`)).status).toBe(401);
    expect((await t.api(null).get(`/groups/${G}/leaderboard`)).status).toBe(401);
    expect((await t.api(null).get('/leaderboards/players')).status).toBe(401);
    expect((await t.api(null).get('/leaderboards/clans')).status).toBe(401);
    expect((await api('out').get(`/groups/${G}/today`)).status).toBe(404);
    expect((await api('out').get(`/groups/${G}/leaderboard`)).status).toBe(404);
    expect((await api('a').get(`/groups/${G}/leaderboard?period=year`)).status).toBe(400);
    expect((await api('a').get('/leaderboards/players?period=year')).status).toBe(400);
    expect((await api('a').get('/leaderboards/players?limit=0')).status).toBe(400);
    expect((await api('a').get('/groups/not-a-uuid/today')).status).toBe(400);
  });
});

describe('before anyone plays', () => {
  it('shows zeros, and the boards are empty', async () => {
    const today = await api('a').get(`/groups/${G}/today`);
    expect(today.body).toEqual([
      { gameId: 'wordle', done: false, membersDone: 0, membersTotal: 4, bonusActive: false },
      { gameId: 'connections', done: false, membersDone: 0, membersTotal: 4, bonusActive: false },
    ]);
    const board = await api('a').get(`/groups/${G}/leaderboard`);
    expect(board.body.period).toBe('all');
    expect(board.body.entries).toHaveLength(4); // every member is listed, even at 0
    expect(board.body.entries.every((e: { points: number; rank: number }) => e.points === 0 && e.rank === 1)).toBe(true);
    expect((await api('a').get('/leaderboards/players')).body).toEqual({ period: 'all', entries: [], me: null });
    // Clans are listed even before they score.
    const clans = (await api('a').get('/leaderboards/clans')).body;
    expect(clans.entries.map((e: { name: string; points: number }) => [e.name, e.points])).toEqual([
      ['Gamma', 0],
      ['Kappa', 0],
    ]);
  });
});

describe('group today, group bonus and the group board (day 1)', () => {
  it('tracks progress and activates the bonus at 3 of 4', async () => {
    await play('a', 'wordle', wordleText(START, 1)); // 100
    await play('b', 'wordle', wordleText(START, 3)); // 70
    let today = (await api('a').get(`/groups/${G}/today`)).body;
    expect(today[0]).toEqual({ gameId: 'wordle', done: true, membersDone: 2, membersTotal: 4, bonusActive: false });
    expect((await api('c').get(`/groups/${G}/today`)).body[0]).toMatchObject({ done: false, membersDone: 2 });

    // 2 of 4: no bonus yet.
    let board = (await api('a').get(`/groups/${G}/leaderboard`)).body;
    expect(board.entries.slice(0, 2).map((e: { points: number }) => e.points)).toEqual([100, 70]);

    await play('c', 'wordle', wordleText(START, 6)); // 25
    today = (await api('c').get(`/groups/${G}/today`)).body;
    expect(today[0]).toEqual({ gameId: 'wordle', done: true, membersDone: 3, membersTotal: 4, bonusActive: true });

    board = (await api('d').get(`/groups/${G}/leaderboard?period=day`)).body;
    expect(board.period).toBe('day');
    expect(board.entries.map((e: { userId: string; points: number; rank: number }) => [e.userId, e.points, e.rank])).toEqual([
      [id.a, 125, 1], // 100 + 25%
      [id.b, 88, 2], // 70 + 18 (17.5 rounds up)
      [id.c, 31, 3], // 25 + 6
      [id.d, 0, 4],
    ]);
    expect(board.me).toMatchObject({ userId: id.d, rank: 4, points: 0 });
    expect(board.entries[0]).toMatchObject({ displayName: 'a', streakDays: 1 });
  });

  it('only the group\'s chosen games count in group scope', async () => {
    await play('d', 'noillirk', 'done'); // not a Gamma game: 50 points globally, nothing in Gamma
    const board = (await api('a').get(`/groups/${G}/leaderboard`)).body;
    expect(board.entries.find((e: { userId: string }) => e.userId === id.d).points).toBe(0);
  });

  it('a small group (2 members) never earns the bonus, even at 100%', async () => {
    await play('e', 'wordle', wordleText(START, 2)); // 85; a already played
    const today = (await api('a').get(`/groups/${H}/today`)).body;
    expect(today).toEqual([{ gameId: 'wordle', done: true, membersDone: 2, membersTotal: 2, bonusActive: false }]);
    const board = (await api('e').get(`/groups/${H}/leaderboard`)).body;
    expect(board.entries.map((e: { points: number }) => e.points)).toEqual([100, 85]);
  });

  it('two groups can disagree about the same result', async () => {
    // a's 100 is worth 125 in Gamma (bonus) but 100 in Duo; the global board uses base points.
    const gamma = (await api('a').get(`/groups/${G}/leaderboard`)).body;
    const duo = (await api('a').get(`/groups/${H}/leaderboard`)).body;
    expect(gamma.me.points).toBe(125);
    expect(duo.me.points).toBe(100);
  });
});

describe('global player board', () => {
  it('ranks by base points with ties sharing a rank, and only lists scorers', async () => {
    await play('f', 'wordle', wordleText(START, 2)); // 85, ties with e
    const board = (await api('out').get('/leaderboards/players')).body;
    expect(board.period).toBe('all');
    expect(board.me).toBeNull(); // 'out' has no points
    expect(board.entries.map((e: { displayName: string; points: number; rank: number }) => [e.displayName, e.points, e.rank])).toEqual([
      ['a', 100, 1],
      ['e', 85, 2],
      ['f', 85, 2],
      ['b', 70, 4],
      ['d', 50, 5],
      ['c', 25, 6],
    ]);
    expect(board.entries[0]).toMatchObject({ userId: id.a, streakDays: 1 });
  });

  it('paginates and always returns the caller\'s own row', async () => {
    const page = (await api('c').get('/leaderboards/players?limit=2&offset=1')).body;
    expect(page.entries.map((e: { displayName: string }) => e.displayName)).toEqual(['e', 'f']);
    expect(page.me).toMatchObject({ displayName: 'c', rank: 6, points: 25 });
  });
});

describe('clan board', () => {
  it('lists only clans, ranks by the sum of member points (bonus included), and reports a streak', async () => {
    const board = (await api('out').get('/leaderboards/clans')).body;
    expect(board.entries).toEqual([
      { rank: 1, groupId: G, name: 'Gamma', memberCount: 4, points: 125 + 88 + 31, streakDays: 1, isMine: false },
      { rank: 2, groupId: K, name: 'Kappa', memberCount: 2, points: 85 + 85, streakDays: 1, isMine: false },
    ]);
    // Duo (H) is not a clan.
    expect(board.entries.some((e: { groupId: string }) => e.groupId === H)).toBe(false);
  });

  it('paginates', async () => {
    const page = (await api('a').get('/leaderboards/clans?limit=1&offset=1')).body;
    expect(page.entries).toHaveLength(1);
    expect(page.entries[0]).toMatchObject({ name: 'Kappa', rank: 2 });
  });

  it('flags the caller\'s clans with isMine and returns their clan as `me`', async () => {
    const asA = (await api('a').get('/leaderboards/clans')).body;
    expect(asA.entries.map((e: { name: string; isMine: boolean }) => [e.name, e.isMine])).toEqual([
      ['Gamma', true],
      ['Kappa', false],
    ]);
    expect(asA.me).toEqual({ rank: 1, groupId: G, name: 'Gamma', memberCount: 4, points: 244, streakDays: 1, isMine: true });

    // e is in Kappa (a clan) and in Duo (not a clan).
    const asE = (await api('e').get('/leaderboards/clans')).body;
    expect(asE.entries.map((e: { isMine: boolean }) => e.isMine)).toEqual([false, true]);
    expect(asE.me).toMatchObject({ rank: 2, groupId: K, name: 'Kappa', isMine: true });
  });

  it('pins `me` with its real rank when the caller\'s clan is outside the page', async () => {
    const page = (await api('e').get('/leaderboards/clans?limit=1')).body;
    expect(page.entries).toHaveLength(1);
    expect(page.entries[0]).toMatchObject({ name: 'Gamma', isMine: false });
    expect(page.me).toMatchObject({ rank: 2, groupId: K, name: 'Kappa', points: 170, isMine: true });
  });

  it('`me` is null (and no entry is mine) for someone in no clan', async () => {
    const board = (await api('out').get('/leaderboards/clans')).body;
    expect(board.me).toBeNull();
    expect(board.entries.some((e: { isMine: boolean }) => e.isMine)).toBe(false);
  });

  it('removing clan status removes the group', async () => {
    await api('e').patch(`/groups/${K}`, { isClan: false });
    expect((await api('a').get('/leaderboards/clans')).body.entries).toHaveLength(1);
    await api('e').patch(`/groups/${K}`, { isClan: true });
  });
});

describe('periods (UTC days, by submission time)', () => {
  it('day = today only, week = last 7 days, all = forever', async () => {
    t.advance(DAY); // Dec 12 12:00Z
    await play('b', 'connections', connectionsText('2026-12-12', 0)); // 100 + (no bonus: 1 of 4)

    const players = async (p: string) =>
      Object.fromEntries(
        (await api('a').get(`/leaderboards/players?period=${p}`)).body.entries.map((e: { displayName: string; points: number }) => [e.displayName, e.points]),
      );
    expect(await players('day')).toEqual({ b: 100 });
    expect(await players('week')).toMatchObject({ a: 100, b: 170, e: 85 });
    expect(await players('all')).toMatchObject({ b: 170 });

    t.advance(6 * DAY); // Dec 18: Dec 11 is the 8th day back; Dec 12 is the 7th
    expect(await players('week')).toMatchObject({ b: 100 });
    expect((await players('week')).a).toBeUndefined();
    t.advance(DAY); // Dec 19: Dec 12 falls out too
    expect(await players('week')).toEqual({});
    expect((await players('all')).a).toBe(100);

    const groupWeek = (await api('a').get(`/groups/${G}/leaderboard?period=week`)).body;
    expect(groupWeek.entries.every((e: { points: number }) => e.points === 0)).toBe(true);
    const groupAll = (await api('a').get(`/groups/${G}/leaderboard?period=all`)).body;
    expect(groupAll.entries.find((e: { userId: string }) => e.userId === id.a).points).toBe(125);
    // b: 88 from day one, +100 connections on day two.
    expect(groupAll.entries.find((e: { userId: string }) => e.userId === id.b).points).toBe(188);
  });

  it('streaks drop on the boards after missed days', async () => {
    const board = (await api('a').get('/leaderboards/players')).body;
    expect(board.entries.every((e: { streakDays: number }) => e.streakDays === 0)).toBe(true);
    const clans = (await api('a').get('/leaderboards/clans')).body;
    expect(clans.entries.every((e: { streakDays: number }) => e.streakDays === 0)).toBe(true);
  });
});
