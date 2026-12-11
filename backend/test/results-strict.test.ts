import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest';
import { createTestApp, type TestApp } from './helpers.js';
import { START, submit, wordleText } from './results-helpers.js';

// Flip the friend-trust policy off for this file only.
vi.mock('../src/config/scoring.js', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../src/config/scoring.js')>()),
  UNPARSEABLE_COUNTS_AS_DONE: false,
}));

let t: TestApp;
let token: string;
beforeAll(async () => {
  t = await createTestApp();
  token = (await t.login('strict@example.com')).token;
});
afterAll(() => t.close());

describe('UNPARSEABLE_COUNTS_AS_DONE = false', () => {
  it('rejects unparseable text and MANUAL, stores nothing, and keeps chat locked', async () => {
    const api = t.api(token);
    const bad = await submit(api, 'wordle', 'I did it!');
    expect(bad.body).toMatchObject({ accepted: false, score: null, chatUnlocked: false, reason: 'UNPARSEABLE' });
    const manual = await submit(api, 'wordle', '', { source: 'MANUAL' });
    expect(manual.body).toMatchObject({ accepted: false, chatUnlocked: false, reason: 'UNPARSEABLE' });
    expect((await api.get('/results/today')).body).toEqual([]);
    expect((await api.get('/me')).body.streakDays).toBe(0);
  });

  it('still accepts real share text', async () => {
    const res = await submit(t.api(token), 'wordle', wordleText(START, 2));
    expect(res.body).toMatchObject({ accepted: true, chatUnlocked: true });
  });
});
