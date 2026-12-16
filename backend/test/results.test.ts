import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { createTestApp, type TestApp } from './helpers.js';
import { DAY, HOUR, START, connectionsText, krillionNo, krillionText, submit, wordleNo, wordleText } from './results-helpers.js';

let t: TestApp;
const tok: Record<string, string> = {};

beforeAll(async () => {
  t = await createTestApp();
  for (const n of ['ann', 'ben', 'cy', 'dee', 'eve', 'fay', 'gus', 'hal', 'ivy', 'jo']) {
    tok[n] = (await t.login(`${n}@example.com`)).token;
  }
});
afterAll(() => t.close());

describe('the Wordle epoch used by the tests', () => {
  it('matches the known anchor #1000 = 2024-03-15', () => {
    expect(wordleNo('2024-03-15')).toBe(1000);
    expect(wordleNo(START)).toBe(2001);
  });
});

describe('POST /results validation', () => {
  it('requires auth, a known game, a valid source and capturedAt', async () => {
    expect((await submit(t.api(null), 'wordle', 'x')).status).toBe(401);
    const api = t.api(tok.ann!);
    expect((await submit(api, 'chess', 'x')).status).toBe(400);
    expect((await submit(api, 'wordle', 'x', { source: 'TELEPATHY' })).status).toBe(400);
    expect((await api.post('/results', { gameId: 'wordle', text: 'x', source: 'PASTE' })).status).toBe(400);
    expect((await api.post('/results', { gameId: 'wordle', source: 'PASTE', capturedAt: 1 })).status).toBe(400);
    // A bad timezone is ignored, not rejected (see results-chat.test.ts).
    expect((await submit(api, 'wordle', 'x', { timezone: 'Mars/Olympus' })).status).toBe(200);
    expect((await submit(api, 'wordle', 'x'.repeat(4001))).status).toBe(400);
  });
});

describe('accepting a result', () => {
  it('parses, scores, unlocks chat, and lists it under /results/today', async () => {
    const api = t.api(tok.ann!);
    const res = await submit(api, 'wordle', wordleText(START, 3));
    expect(res.status).toBe(200);
    expect(res.body).toEqual({
      accepted: true,
      duplicate: false,
      puzzleId: '2001',
      score: { points: 70, summary: '3/6', detail: { guesses: 3, maxGuesses: 6, solved: true, hardMode: false } },
      chatUnlocked: true,
      reason: null,
    });

    const today = await api.get('/results/today');
    expect(today.status).toBe(200);
    expect(today.body).toHaveLength(1);
    expect(today.body[0]).toMatchObject({ gameId: 'wordle', puzzleId: '2001', score: { points: 70, summary: '3/6' } });
    expect(typeof today.body[0].submittedAt).toBe('string');
    expect((await t.api(tok.ben!).get('/results/today')).body).toEqual([]);
  });

  it('adds the points to /me totalPoints', async () => {
    const me = await t.api(tok.ann!).get('/me');
    expect(me.body.totalPoints).toBe(70);
  });

  it('accepts every capture source, including SHARE_INTENT', async () => {
    const sources = ['WEB_SHARE', 'CLIPBOARD', 'PASTE', 'SHARE_INTENT'];
    for (const [i, source] of sources.entries()) {
      const api = t.api(tok[['ben', 'cy', 'dee', 'eve'][i]!]!);
      const res = await submit(api, 'wordle', wordleText(START, 4), { source });
      expect(res.body, source).toMatchObject({ accepted: true, duplicate: false });
    }
  });

  it('scores each game by its own parser and applies the weight', async () => {
    const api = t.api(tok.fay!);
    const conn = await submit(api, 'connections', connectionsText(START, 1));
    expect(conn.body).toMatchObject({ accepted: true, puzzleId: String(Math.round((Date.parse(START) - Date.parse('2023-06-12')) / DAY) + 1) });
    expect(conn.body.score).toMatchObject({ points: 80, summary: '1 mistake' });
    const mini = await submit(api, 'nyt-mini', 'I solved the 12/11/2026 New York Times Mini Crossword in 0:42!');
    expect(mini.body).toMatchObject({ accepted: true, puzzleId: START });
    expect(mini.body.score.summary).toBe('0:42');
    const globle = await submit(api, 'globle', '🌎 Dec 11, 2026 🌎\n🔥 1 | Avg. Guesses: 5.0\n🟥🟧🟨🟩');
    expect(globle.body.score).toMatchObject({ points: 85, summary: '4 guesses' });
    expect(globle.body.puzzleId).toBe(START);
  });
});

describe('idempotency', () => {
  it('a resubmit returns the original result flagged duplicate, with no extra points', async () => {
    const api = t.api(tok.gus!);
    const first = await submit(api, 'wordle', wordleText(START, 2));
    expect(first.body).toMatchObject({ accepted: true, duplicate: false });
    const again = await submit(api, 'wordle', wordleText(START, 6));
    expect(again.body).toMatchObject({ accepted: true, duplicate: true, puzzleId: '2001', chatUnlocked: true, reason: null });
    expect(again.body.score).toEqual(first.body.score);
    expect((await api.get('/me')).body.totalPoints).toBe(85);
    expect((await api.get('/results/today')).body).toHaveLength(1);
  });
});

describe('puzzle validation', () => {
  it('rejects text from another game with WRONG_GAME', async () => {
    const res = await submit(t.api(tok.hal!), 'connections', wordleText(START));
    expect(res.body).toMatchObject({ accepted: false, duplicate: false, score: null, chatUnlocked: false, reason: 'WRONG_GAME' });
    expect((await submit(t.api(tok.hal!), 'krillion', wordleText(START))).body.reason).toBe('WRONG_GAME');
    expect((await t.api(tok.hal!).get('/results/today')).body).toEqual([]);
  });

  it('rejects puzzles more than a day away with WRONG_PUZZLE and stores nothing', async () => {
    const api = t.api(tok.hal!);
    for (const date of ['2026-12-09', '2026-12-13', '2025-01-01']) {
      const res = await submit(api, 'wordle', wordleText(date));
      expect(res.body, date).toMatchObject({ accepted: false, score: null, reason: 'WRONG_PUZZLE', puzzleId: String(wordleNo(date)) });
    }
    expect((await submit(api, 'connections', connectionsText('2026-12-01'))).body.reason).toBe('WRONG_PUZZLE');
    expect((await submit(api, 'nyt-mini', 'I solved the 11/02/2026 New York Times Mini Crossword in 0:42!')).body.reason).toBe('WRONG_PUZZLE');
    expect((await api.get('/me')).body.totalPoints).toBe(0);
  });

  it('allows one day of skew; yesterday and tomorrow count but do not unlock today\'s chat', async () => {
    const yesterday = await submit(t.api(tok.ivy!), 'wordle', wordleText('2026-12-10', 5));
    expect(yesterday.body).toMatchObject({ accepted: true, puzzleId: '2000', chatUnlocked: false });
    const tomorrow = await submit(t.api(tok.jo!), 'wordle', wordleText('2026-12-12', 5));
    expect(tomorrow.body).toMatchObject({ accepted: true, puzzleId: '2002', chatUnlocked: true });
  });

  it('uses the request timezone for LOCAL_MIDNIGHT games', async () => {
    // Kiritimati is UTC+14: at 12:00Z it is already Dec 12 there, so Dec 13's puzzle is only +1.
    const api = t.api(tok.cy!);
    const text = wordleText('2026-12-13', 3);
    expect((await submit(api, 'wordle', text)).body.reason).toBe('WRONG_PUZZLE');
    const res = await submit(api, 'wordle', text, { timezone: 'Pacific/Kiritimati' });
    expect(res.body).toMatchObject({ accepted: true, puzzleId: '2003', chatUnlocked: true });
  });

  it('falls back to the profile timezone', async () => {
    const api = t.api(tok.dee!);
    await api.patch('/me', { timezone: 'Pacific/Kiritimati' });
    const res = await submit(api, 'wordle', wordleText('2026-12-13', 3));
    expect(res.body).toMatchObject({ accepted: true, puzzleId: '2003' });
  });
});

describe('unparseable text and MANUAL (friend-trust default)', () => {
  it('stores it, scores 0, flags UNPARSEABLE, and still unlocks chat', async () => {
    const api = t.api(tok.ann!);
    const res = await submit(api, 'connections', 'lol I finished it');
    expect(res.body).toEqual({
      accepted: true,
      duplicate: false,
      puzzleId: null,
      score: { points: 0, summary: 'Unscored', detail: {} },
      chatUnlocked: true,
      reason: 'UNPARSEABLE',
    });
    const again = await submit(api, 'connections', 'still done');
    expect(again.body).toMatchObject({ accepted: true, duplicate: true, reason: 'UNPARSEABLE' });
    const today = (await api.get('/results/today')).body.filter((r: { gameId: string }) => r.gameId === 'connections');
    expect(today).toHaveLength(1);
  });

  it('a real result for the same game-day replaces the placeholder (no double count)', async () => {
    const api = t.api(tok.ann!);
    const before = (await api.get('/me')).body.totalPoints;
    const res = await submit(api, 'connections', connectionsText(START, 0));
    expect(res.body).toMatchObject({ accepted: true, duplicate: false, reason: null });
    expect(res.body.score.points).toBe(100);
    expect((await api.get('/me')).body.totalPoints).toBe(before + 100);
    expect((await api.get('/results/today')).body.filter((r: { gameId: string }) => r.gameId === 'connections')).toHaveLength(1);
    // And unparseable text afterwards does not undo or add anything.
    const later = await submit(api, 'connections', 'whatever');
    expect(later.body).toMatchObject({ accepted: true, duplicate: true, reason: null });
    expect(later.body.score.points).toBe(100);
  });

  it('MANUAL is unscored, null score, unlocks chat, and ignores the text', async () => {
    const api = t.api(tok.ben!);
    const res = await submit(api, 'nyt-crossword', '', { source: 'MANUAL' });
    expect(res.body).toEqual({ accepted: true, duplicate: false, puzzleId: null, score: null, chatUnlocked: true, reason: null });
    const today = (await api.get('/results/today')).body.find((r: { gameId: string }) => r.gameId === 'nyt-crossword');
    expect(today).toMatchObject({ gameId: 'nyt-crossword', score: null });
    const dup = await submit(api, 'nyt-crossword', 'I solved the Friday NYT Crossword in 12:34!', { source: 'MANUAL' });
    expect(dup.body.duplicate).toBe(true);
    // The real share text later upgrades it to a scored result.
    const real = await submit(api, 'nyt-crossword', 'I solved the Friday NYT Crossword in 12:34!');
    expect(real.body).toMatchObject({ accepted: true, duplicate: false });
    expect(real.body.score.points).toBeGreaterThan(0);
  });
});

describe('games with no known format use the generic fallback', () => {
  it('gives participation points and one result per game-day', async () => {
    const api = t.api(tok.eve!);
    const res = await submit(api, 'noillirk', 'Noillirk today: 5/7, top 10%!');
    expect(res.body).toMatchObject({ accepted: true, duplicate: false, puzzleId: START });
    expect(res.body.score).toMatchObject({ points: 50, summary: 'Completed' });
    expect((await submit(api, 'noillirk', 'second try')).body).toMatchObject({ accepted: true, duplicate: true });
    expect((await submit(api, 'noillirk', '   ')).body).toMatchObject({ accepted: true, duplicate: true });
    expect((await submit(t.api(tok.fay!), 'minute-cryptic', '   ')).body.reason).toBe('UNPARSEABLE');
  });
});

describe('Krillion', () => {
  it('is anchored: #154 is 2026-12-16 and today in the tests is #149', () => {
    expect(krillionNo('2026-12-16')).toBe(154);
    expect(krillionNo(START)).toBe(149);
  });

  it('scores 355 as 355/450 (about 79), keyed by puzzle number, and is idempotent', async () => {
    const api = t.api((await t.login('kri1@example.com')).token);
    const res = await submit(api, 'krillion', krillionText(START, 355));
    expect(res.body).toMatchObject({ accepted: true, duplicate: false, puzzleId: '149', chatUnlocked: true, reason: null });
    expect(res.body.score).toMatchObject({ points: 79, summary: '355 pts' });
    expect(res.body.score.detail).toMatchObject({ score: 355, maxScore: 700, missedPrompts: 0 });
    const again = await submit(api, 'krillion', krillionText(START, 700));
    expect(again.body).toMatchObject({ accepted: true, duplicate: true, puzzleId: '149' });
    expect(again.body.score).toEqual(res.body.score);
    expect((await api.get('/me')).body.totalPoints).toBe(79);
  });

  it('gives the top tier (450 and up) the full 100 points', async () => {
    const api = t.api((await t.login('kri2@example.com')).token);
    expect((await submit(api, 'krillion', krillionText(START, 450))).body.score.points).toBe(100);
    const api2 = t.api((await t.login('kri2b@example.com')).token);
    expect((await submit(api2, 'krillion', krillionText(START, 700))).body.score.points).toBe(100);
  });

  it('rejects another day\'s puzzle with WRONG_PUZZLE and stores nothing', async () => {
    const api = t.api((await t.login('kri3@example.com')).token);
    const res = await submit(api, 'krillion', krillionText('2026-12-01'));
    expect(res.body).toMatchObject({ accepted: false, score: null, reason: 'WRONG_PUZZLE', puzzleId: String(krillionNo('2026-12-01')) });
    expect((await api.get('/results/today')).body).toEqual([]);
  });

  it('follows the UNPARSEABLE policy for text that is not a Krillion share (no generic credit)', async () => {
    const api = t.api((await t.login('kri4@example.com')).token);
    const res = await submit(api, 'krillion', 'Krillion today: 5/7, top 10%!');
    expect(res.body).toMatchObject({ accepted: true, duplicate: false, score: { points: 0 }, chatUnlocked: true, reason: 'UNPARSEABLE' });
    // An impossible score is treated the same way.
    const over = await submit(t.api((await t.login('kri5@example.com')).token), 'krillion', krillionText(START, 701));
    expect(over.body).toMatchObject({ accepted: true, score: { points: 0 }, reason: 'UNPARSEABLE' });
  });

  it('flags Krillion text sent for another game as WRONG_GAME, in both directions', async () => {
    const api = t.api((await t.login('kri6@example.com')).token);
    expect((await submit(api, 'wordle', krillionText(START))).body).toMatchObject({ accepted: false, reason: 'WRONG_GAME' });
    // Noillirk and Minellion stay generic, but a recognisable Krillion share is still flagged.
    expect((await submit(api, 'noillirk', krillionText(START))).body).toMatchObject({ accepted: false, reason: 'WRONG_GAME' });
    expect((await submit(api, 'minellion', krillionText(START))).body).toMatchObject({ accepted: false, reason: 'WRONG_GAME' });
    expect((await submit(api, 'krillion', wordleText(START))).body).toMatchObject({ accepted: false, reason: 'WRONG_GAME' });
    expect((await api.get('/results/today')).body).toEqual([]);
  });
});

// Keep time-travelling tests last: the clock only moves forward.
describe('reset rules and the game-day', () => {
  it('UTC_AT games roll over at their fixed UTC time (Poople 08:00)', async () => {
    const api = t.api(tok.gus!);
    expect((await submit(api, 'poople', 'POOP ladder done')).body).toMatchObject({ accepted: true, duplicate: false, puzzleId: START });
    // 06:00 UTC on Dec 12: still Dec 11's puzzle.
    t.advance(18 * HOUR);
    expect((await submit(api, 'poople', 'POOP ladder done again')).body).toMatchObject({ duplicate: true, chatUnlocked: true });
    expect((await api.get('/results/today')).body.some((r: { gameId: string }) => r.gameId === 'poople')).toBe(true);
    // 08:00 UTC on Dec 12: new puzzle.
    t.advance(2 * HOUR);
    expect((await api.get('/results/today')).body.some((r: { gameId: string }) => r.gameId === 'poople')).toBe(false);
    const next = await submit(api, 'poople', 'POOP ladder done again');
    expect(next.body).toMatchObject({ accepted: true, duplicate: false, puzzleId: '2026-12-12', chatUnlocked: true });
  });

  it('LOCAL_MIDNIGHT games roll over per timezone and today\'s list resets', async () => {
    // Clock is now 2026-12-12T08:00Z. Wordle #2002 is today in UTC.
    const api = t.api(tok.ann!);
    expect((await api.get('/results/today')).body.some((r: { gameId: string }) => r.gameId === 'wordle')).toBe(false);
    expect((await submit(api, 'wordle', wordleText('2026-12-12', 1))).body).toMatchObject({ accepted: true, puzzleId: '2002', chatUnlocked: true });
    // Yesterday's puzzle replayed is allowed by the tolerance but is not "today's".
    expect((await submit(t.api(tok.eve!), 'wordle', wordleText('2026-12-11', 3))).body.chatUnlocked).toBe(false);
    // In New York it is still Dec 12 at 03:00 local, in Auckland already Dec 12 21:00; both are fine for #2002.
    expect((await submit(t.api(tok.fay!), 'wordle', wordleText('2026-12-12', 3), { timezone: 'America/New_York' })).body.accepted).toBe(true);
    t.advance(DAY);
    expect((await t.api(tok.ann!).get('/results/today')).body.some((r: { gameId: string }) => r.gameId === 'wordle')).toBe(false);
  });
});
