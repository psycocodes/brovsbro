import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { computeStreak } from '../src/modules/scoring/streaks.js';
import { createTestApp, type TestApp } from './helpers.js';
import { DAY, connectionsText, submit, wordleText } from './results-helpers.js';

describe('computeStreak (pure)', () => {
  const today = '2026-12-11';
  it('counts consecutive days ending today', () => {
    expect(computeStreak(['2026-12-11', '2026-12-10', '2026-12-09'], today)).toBe(3);
  });
  it('stays alive when today has no result yet but yesterday does', () => {
    expect(computeStreak(['2026-12-10', '2026-12-09'], today)).toBe(2);
  });
  it('is 0 once a full day was missed', () => {
    expect(computeStreak(['2026-12-09', '2026-12-08'], today)).toBe(0);
    expect(computeStreak([], today)).toBe(0);
  });
  it('stops at the first gap', () => {
    expect(computeStreak(['2026-12-11', '2026-12-10', '2026-12-08', '2026-12-07'], today)).toBe(2);
  });
  it('lets a result one day ahead (timezone skew) anchor the streak', () => {
    expect(computeStreak(['2026-12-12', '2026-12-11', '2026-12-10'], today)).toBe(3);
  });
  it('handles month and year boundaries', () => {
    expect(computeStreak(['2027-01-01', '2026-12-31', '2026-12-30'], '2027-01-01')).toBe(3);
  });
});

describe('streakDays on GET /me', () => {
  let t: TestApp;
  let ann: string;
  let ben: string;
  beforeAll(async () => {
    t = await createTestApp();
    ann = (await t.login('ann@example.com')).token;
    ben = (await t.login('ben@example.com')).token;
  });
  afterAll(() => t.close());

  const streak = async (token: string) => (await t.api(token).get('/me')).body.streakDays as number;
  const dateNow = () => new Date(Date.parse('2026-12-11T12:00:00Z') + elapsed).toISOString().slice(0, 10);
  let elapsed = 0;
  const nextDay = () => {
    t.advance(DAY);
    elapsed += DAY;
  };

  it('starts at 0 and becomes 1 after the first result', async () => {
    expect(await streak(ann)).toBe(0);
    await submit(t.api(ann), 'wordle', wordleText(dateNow()));
    expect(await streak(ann)).toBe(1);
  });

  it('several games on one day still count as one day', async () => {
    await submit(t.api(ann), 'connections', connectionsText(dateNow()));
    await submit(t.api(ann), 'krillion', 'done');
    expect(await streak(ann)).toBe(1);
  });

  it('grows on consecutive days, any game', async () => {
    nextDay();
    // Not played yet today: the streak is still alive from yesterday.
    expect(await streak(ann)).toBe(1);
    await submit(t.api(ann), 'connections', connectionsText(dateNow()));
    expect(await streak(ann)).toBe(2);
    nextDay();
    await submit(t.api(ann), 'wordle', wordleText(dateNow()));
    expect(await streak(ann)).toBe(3);
  });

  it('counts unparseable and MANUAL results (friend-trust default)', async () => {
    await submit(t.api(ben), 'wordle', 'meh', { source: 'PASTE' });
    nextDay();
    await submit(t.api(ben), 'wordle', '', { source: 'MANUAL' });
    expect(await streak(ben)).toBe(2);
  });

  it('resets after a missed day', async () => {
    // The previous test moved the clock a day on: ann last played yesterday.
    expect(await streak(ann)).toBe(3);
    nextDay(); // now two days ago
    expect(await streak(ann)).toBe(0);
    await submit(t.api(ann), 'wordle', wordleText(dateNow()));
    expect(await streak(ann)).toBe(1);
  });

  it('uses the user\'s timezone for "today"', async () => {
    // Auckland is far ahead of UTC; a result dated "yesterday" in UTC may be today there.
    const cy = (await t.login('cy@example.com')).token;
    await t.api(cy).patch('/me', { timezone: 'Pacific/Auckland' });
    await submit(t.api(cy), 'krillion', 'done');
    expect(await streak(cy)).toBe(1);
  });

  it('shows up on /me totalPoints alongside', async () => {
    expect((await t.api(ann).get('/me')).body.totalPoints).toBeGreaterThan(0);
  });
});
