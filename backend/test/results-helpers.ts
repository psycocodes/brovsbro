import type { Api, TestApp } from './helpers.js';

export const DAY = 86_400_000;
export const HOUR = 3_600_000;

/** Test clock starts at 2026-12-11T12:00:00Z (see helpers.ts). */
export const START = '2026-12-11';

/** Wordle number on an ISO date: independent re-derivation of the 2021-06-19 epoch (#0). */
export function wordleNo(date: string): number {
  return (Date.parse(date) - Date.parse('2021-06-19')) / DAY;
}

export function wordleText(date: string, guesses: number | 'X' = 3): string {
  return `Wordle ${wordleNo(date).toLocaleString('en-US')} ${guesses}/6\n\n⬛🟨⬛⬛⬛\n🟩🟩🟩🟩🟩`;
}

/** Connections #1 = 2023-06-12. */
export function connectionsText(date: string, mistakes = 0): string {
  const n = (Date.parse(date) - Date.parse('2023-06-12')) / DAY + 1;
  const wrong = Array.from({ length: mistakes }, () => '🟦🟩🟦🟦').join('\n');
  return `Connections\nPuzzle #${n}\n${wrong ? wrong + '\n' : ''}🟨🟨🟨🟨\n🟩🟩🟩🟩\n🟦🟦🟦🟦\n🟪🟪🟪🟪`;
}

/** Krillion #1 = 2026-07-16 (one puzzle number: #154 = 2026-12-16). */
export function krillionNo(date: string): number {
  return (Date.parse(date) - Date.parse('2026-07-16')) / DAY + 1;
}

export function krillionText(date: string, score = 355): string {
  return `Krillion #${krillionNo(date)} 🦐\n${score}\n\n🦑🦑🐟🐟🏮🐟🦑`;
}

export function submit(api: Api, gameId: string, text: string, extra: { source?: string; timezone?: string } = {}) {
  return api.post('/results', {
    gameId,
    text,
    source: extra.source ?? 'PASTE',
    capturedAt: 1_700_000_000_000,
    ...(extra.timezone ? { timezone: extra.timezone } : {}),
  });
}

/** Creates a group owned by `owner` that every token in `others` joins. */
export async function makeGroup(
  t: TestApp,
  owner: string,
  name: string,
  gameIds: string[],
  others: string[] = [],
  opts: { isClan?: boolean } = {},
): Promise<string> {
  const g = (await t.api(owner).post('/groups', { name, gameIds })).body;
  for (const o of others) await t.api(o).post('/groups/join', { inviteCode: g.inviteCode });
  if (opts.isClan) await t.api(owner).patch(`/groups/${g.id}`, { isClan: true });
  return g.id as string;
}
