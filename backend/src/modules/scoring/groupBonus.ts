import { GROUP_BONUS } from '../../config/scoring.js';

/**
 * THE group bonus rule, in one place so Kai can swap it. Defaults live in config/scoring.ts.
 *
 * Default rule: for a group, game and game-day, the bonus is ACTIVE when the group has at least
 * `minMembers` members and at least `minFraction` of them have an accepted result for that game on
 * that game-day. When active, every member who has such a result earns `bonusPercent`% extra points
 * on it. The bonus only exists inside group-scoped boards (group leaderboard, clan board); the
 * global player board and `GET /me` use base points.
 *
 * "Members" means the group's current members (not membership at the time of play).
 */
export interface BonusConfig {
  minMembers: number;
  minFraction: number;
  bonusPercent: number;
}

export interface BonusResult {
  userId: string;
  gameId: string;
  gameDay: string;
  /** Base points (before the bonus). */
  points: number;
}

/** Whether `membersDone` of `membersTotal` activates the bonus. Also drives GET /groups/{id}/today. */
export function isBonusActive(membersDone: number, membersTotal: number, cfg: BonusConfig = GROUP_BONUS): boolean {
  return membersTotal >= cfg.minMembers && membersDone >= cfg.minFraction * membersTotal;
}

export const bonusKey = (r: { userId: string; gameId: string; gameDay: string }): string =>
  `${r.userId}|${r.gameId}|${r.gameDay}`;

/** Bonus points per result (key = bonusKey). Results with no bonus are absent. */
export function computeGroupBonuses(
  memberCount: number,
  groupResults: readonly BonusResult[],
  cfg: BonusConfig = GROUP_BONUS,
): Map<string, number> {
  const usersByGameDay = new Map<string, Set<string>>();
  for (const r of groupResults) {
    const k = `${r.gameId}|${r.gameDay}`;
    const set = usersByGameDay.get(k) ?? new Set<string>();
    set.add(r.userId);
    usersByGameDay.set(k, set);
  }
  const out = new Map<string, number>();
  for (const r of groupResults) {
    const done = usersByGameDay.get(`${r.gameId}|${r.gameDay}`)?.size ?? 0;
    if (!isBonusActive(done, memberCount, cfg)) continue;
    const bonus = Math.round((r.points * cfg.bonusPercent) / 100);
    if (bonus > 0) out.set(bonusKey(r), bonus);
  }
  return out;
}
