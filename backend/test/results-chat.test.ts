import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { chatDayStart, hasCompletedToday } from '../src/modules/chat/unlock.js';
import { createChatTestApp, TestSocket, type ChatTestApp } from './chat-helpers.js';
import { START, submit, wordleText } from './results-helpers.js';

let t: ChatTestApp;
let url: string;
const sockets: TestSocket[] = [];

beforeAll(async () => {
  t = await createChatTestApp({ chat: { realtime: { authTimeoutMs: 500, idleTimeoutMs: 5000 } } });
  url = await t.listen();
});
afterAll(async () => {
  for (const s of sockets) s.close();
  await t.close();
});

const ctx = () => ({ db: t.db, now: () => new Date(Date.parse('2026-12-11T12:00:00Z')) }) as never;

describe('POST /results unlocks chat', () => {
  it('opens the rooms and pushes chat_unlocked to the user\'s sockets', async () => {
    const ann = await t.login('ann@example.com');
    expect((await t.api(ann.token).get('/chat/wordle/global')).status).toBe(403);

    const s = new TestSocket(url);
    sockets.push(s);
    await s.open();
    s.send({ type: 'auth', token: ann.token });
    await s.type('ready');

    const res = await submit(t.api(ann.token), 'wordle', wordleText(START, 3));
    expect(res.body).toMatchObject({ accepted: true, chatUnlocked: true });
    expect(await s.waitFor((f) => f.type === 'chat_unlocked')).toEqual({ type: 'chat_unlocked', gameId: 'wordle' });

    expect((await t.api(ann.token).get('/chat/wordle/global')).status).toBe(200);
    expect((await t.api(ann.token).post('/chat/wordle/global', { text: 'gg' })).status).toBe(201);
    // Other games stay locked.
    expect((await t.api(ann.token).get('/chat/connections/global')).status).toBe(403);
  });

  it('does not push again for a duplicate or a rejected result', async () => {
    const ben = await t.login('ben@example.com');
    const s = new TestSocket(url);
    sockets.push(s);
    await s.open();
    s.send({ type: 'auth', token: ben.token });
    await s.type('ready');
    await submit(t.api(ben.token), 'wordle', 'Wordle 5 3/6'); // WRONG_PUZZLE
    await submit(t.api(ben.token), 'wordle', wordleText(START));
    await submit(t.api(ben.token), 'wordle', wordleText(START));
    await s.type('chat_unlocked');
    await new Promise((r) => setTimeout(r, 100));
    expect(s.frames.filter((f) => f.type === 'chat_unlocked')).toHaveLength(1);
  });

  it('unparseable text unlocks chat, matching POST /results chatUnlocked (one flag)', async () => {
    const cy = await t.login('cy@example.com');
    const res = await submit(t.api(cy.token), 'krillion', '');
    expect(res.body).toMatchObject({ accepted: true, reason: 'UNPARSEABLE', chatUnlocked: true });
    expect(await hasCompletedToday(ctx(), cy.user.id, 'krillion')).toBe(true);
    expect((await t.api(cy.token).get('/chat/krillion/global')).status).toBe(200);
  });

  it('a rejected submit leaves chat locked', async () => {
    const dee = await t.login('dee@example.com');
    const res = await submit(t.api(dee.token), 'wordle', 'Wordle 12 3/6');
    expect(res.body).toMatchObject({ accepted: false, chatUnlocked: false });
    expect((await t.api(dee.token).get('/chat/wordle/global')).status).toBe(403);
  });
});

describe('a request timezone is saved to the profile so chat and results agree on "today"', () => {
  const profileTz = async (token: string) => (await t.api(token).get('/me')).body.timezone as string | null;

  it('POST /results with a differing valid zone updates the profile, and chat follows', async () => {
    const eli = await t.login('eli@example.com');
    expect(await profileTz(eli.token)).toBeNull();
    // Kiritimati is UTC+14: at 12:00Z it is already Dec 12 there, so Dec 11's puzzle is yesterday's.
    const res = await submit(t.api(eli.token), 'wordle', wordleText(START, 3), { timezone: 'Pacific/Kiritimati' });
    expect(res.body).toMatchObject({ accepted: true, chatUnlocked: false });
    expect(await profileTz(eli.token)).toBe('Pacific/Kiritimati');
    // Chat reads the profile timezone, so it agrees: still locked (it would be open on the UTC day).
    expect((await t.api(eli.token).get('/chat/wordle/global')).status).toBe(403);
    expect(await hasCompletedToday(ctx(), eli.user.id, 'wordle')).toBe(false);
  });

  it('GET /results/today with a differing valid zone updates the profile', async () => {
    const fay = await t.login('fay@example.com');
    await t.api(fay.token).patch('/me', { timezone: 'Asia/Kolkata' });
    expect((await t.api(fay.token).get('/results/today?timezone=America/New_York')).status).toBe(200);
    expect(await profileTz(fay.token)).toBe('America/New_York');
  });

  it('ignores an invalid zone: the request succeeds and the profile is untouched', async () => {
    const gus = await t.login('gus@example.com');
    const res = await submit(t.api(gus.token), 'wordle', wordleText(START, 3), { timezone: 'Mars/Olympus' });
    expect(res.status).toBe(200);
    expect(res.body).toMatchObject({ accepted: true, chatUnlocked: true });
    expect(await profileTz(gus.token)).toBeNull();

    await t.api(gus.token).patch('/me', { timezone: 'Asia/Kolkata' });
    expect((await t.api(gus.token).get('/results/today?timezone=nonsense')).status).toBe(200);
    expect((await submit(t.api(gus.token), 'connections', 'x', { timezone: '' })).status).toBe(200);
    expect(await profileTz(gus.token)).toBe('Asia/Kolkata');
  });

  it('leaves the profile alone when the zone is omitted or unchanged', async () => {
    const hal = await t.login('hal@example.com');
    await t.api(hal.token).patch('/me', { timezone: 'Europe/Paris' });
    await submit(t.api(hal.token), 'wordle', wordleText(START, 3));
    expect(await profileTz(hal.token)).toBe('Europe/Paris');
    await submit(t.api(hal.token), 'wordle', wordleText(START, 3), { timezone: 'Europe/Paris' });
    expect(await profileTz(hal.token)).toBe('Europe/Paris');
  });
});

describe('chatDayStart follows the reset rule', () => {
  const noon = new Date('2026-12-11T12:00:00Z');
  it('LOCAL_MIDNIGHT uses the user timezone', () => {
    expect(chatDayStart(noon, 'wordle', null).toISOString()).toBe('2026-12-11T00:00:00.000Z');
    expect(chatDayStart(noon, 'wordle', 'Asia/Kolkata').toISOString()).toBe('2026-12-10T18:30:00.000Z');
    expect(chatDayStart(noon, 'wordle', 'America/New_York').toISOString()).toBe('2026-12-11T05:00:00.000Z');
    // 12:00Z is already Dec 12 in Auckland (UTC+13).
    expect(chatDayStart(noon, 'wordle', 'Pacific/Auckland').toISOString()).toBe('2026-12-11T11:00:00.000Z');
  });
  it('UTC_AT uses the fixed reset time', () => {
    expect(chatDayStart(noon, 'poople', null).toISOString()).toBe('2026-12-11T08:00:00.000Z');
    expect(chatDayStart(new Date('2026-12-11T07:00:00Z'), 'poople', 'Asia/Kolkata').toISOString()).toBe('2026-12-10T08:00:00.000Z');
    expect(chatDayStart(noon, 'minellion', null).toISOString()).toBe('2026-12-11T00:00:00.000Z');
  });
});
