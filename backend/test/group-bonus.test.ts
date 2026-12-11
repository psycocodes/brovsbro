import { describe, expect, it } from 'vitest';
import { GROUP_BONUS } from '../src/config/scoring.js';
import { bonusKey, computeGroupBonuses, isBonusActive, type BonusResult } from '../src/modules/scoring/groupBonus.js';

const r = (userId: string, points: number, gameId = 'wordle', gameDay = '2026-12-11'): BonusResult => ({
  userId,
  gameId,
  gameDay,
  points,
});

describe('isBonusActive (default rule: >= 75% of members, group of at least 3)', () => {
  it('uses the configured thresholds', () => {
    expect(GROUP_BONUS).toMatchObject({ minMembers: 3, minFraction: 0.75, bonusPercent: 25 });
  });
  it('needs the fraction', () => {
    expect(isBonusActive(3, 4)).toBe(true);
    expect(isBonusActive(2, 4)).toBe(false);
    expect(isBonusActive(3, 3)).toBe(true);
    expect(isBonusActive(2, 3)).toBe(false);
    expect(isBonusActive(0, 4)).toBe(false);
  });
  it('needs a minimum group size', () => {
    expect(isBonusActive(2, 2)).toBe(false);
    expect(isBonusActive(1, 1)).toBe(false);
  });
  it('accepts a custom rule', () => {
    expect(isBonusActive(2, 2, { minMembers: 2, minFraction: 1, bonusPercent: 10 })).toBe(true);
  });
});

describe('computeGroupBonuses', () => {
  it('gives each qualifying result bonusPercent of its own points', () => {
    const rows = [r('a', 100), r('b', 70), r('c', 40), r('d', 0)];
    const out = computeGroupBonuses(5, rows); // 4 of 5 = 80%
    expect(out.get(bonusKey(rows[0]!))).toBe(25);
    expect(out.get(bonusKey(rows[1]!))).toBe(18); // 17.5 rounds up
    expect(out.get(bonusKey(rows[2]!))).toBe(10);
    expect(out.has(bonusKey(rows[3]!))).toBe(false); // 25% of zero
  });

  it('judges each (game, game-day) on its own', () => {
    const rows = [
      r('a', 100, 'wordle', 'D1'),
      r('b', 100, 'wordle', 'D1'),
      r('c', 100, 'wordle', 'D1'),
      r('a', 100, 'wordle', 'D2'),
      r('b', 100, 'connections', 'D1'),
    ];
    const out = computeGroupBonuses(4, rows);
    expect([...out.keys()].sort()).toEqual(
      [bonusKey(rows[0]!), bonusKey(rows[1]!), bonusKey(rows[2]!)].sort(),
    );
  });

  it('awards nothing below the threshold or in small groups', () => {
    expect(computeGroupBonuses(4, [r('a', 100), r('b', 100)]).size).toBe(0);
    expect(computeGroupBonuses(2, [r('a', 100), r('b', 100)]).size).toBe(0);
  });
});
