/**
 * Game catalog. Source of truth for ids, URLs, completion signal, reset rule and scoring weight.
 * Mirrors docs/games.md and Android's FakeGameRepository (ids must stay identical).
 *
 * `weight` is server-side config and is NEVER returned to clients (see toPublicGame()).
 * Entries marked VERIFY are unconfirmed in docs/games.md.
 */

export type CompletionSignal = 'SHARE_TEXT' | 'MANUAL';

/**
 * When "today's" puzzle rolls over.
 * - LOCAL_MIDNIGHT: the player's local midnight (needs the user's timezone).
 * - UTC_AT: a fixed UTC wall-clock time, "HH:MM".
 */
export type ResetRule = { type: 'LOCAL_MIDNIGHT' } | { type: 'UTC_AT'; time: string };

export interface GameConfig {
  id: string;
  name: string;
  url: string;
  requiresAccount: boolean;
  completion: CompletionSignal;
  resetRule: ResetRule;
  /** How much this game carries toward totals. Server-side only. */
  weight: number;
}

const LOCAL_MIDNIGHT: ResetRule = { type: 'LOCAL_MIDNIGHT' };

export const GAMES: readonly GameConfig[] = [
  {
    id: 'wordle',
    name: 'Wordle',
    url: 'https://www.nytimes.com/games/wordle/index.html',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    id: 'connections',
    name: 'Connections',
    url: 'https://www.nytimes.com/games/connections',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    // VERIFY: docs/games.md says reset "Varies" and share is time-based.
    id: 'nyt-mini',
    name: 'NYT Mini',
    url: 'https://www.nytimes.com/crosswords/game/mini',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    // Needs an NYT Games subscription. VERIFY: exact daily URL and reset.
    id: 'nyt-crossword',
    name: 'NYT Crossword',
    url: 'https://www.nytimes.com/crosswords',
    requiresAccount: true,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    id: 'globle',
    name: 'Globle',
    url: 'https://globle-game.com',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    id: 'worldle',
    name: 'Worldle',
    url: 'https://worldle.teuteuf.fr',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    // Share format parsed from one real sample (parsers/krillion.ts). VERIFY the reset time.
    id: 'krillion',
    name: 'Krillion',
    url: 'https://krillion.io',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    // VERIFY: many clone sites; Wikipedia says it is now "Crowdict". Share format and reset unknown.
    id: 'noillirk',
    name: 'Noillirk',
    url: 'https://crowdict.com',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  {
    // Reset: UTC per a fan site (docs/games.md). VERIFY share format and exact time.
    id: 'minellion',
    name: 'Minellion',
    url: 'https://minellion.io',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: { type: 'UTC_AT', time: '00:00' },
    weight: 1,
  },
  {
    // VERIFY: unknown which game/site; cutle.net is only a guess. 00:00 UTC per one listing.
    id: 'cut-the-shape',
    name: 'Cut the Shape',
    url: 'https://cutle.net',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: { type: 'UTC_AT', time: '00:00' },
    weight: 1,
  },
  {
    // VERIFY: domain. 08:00 UTC per one write-up.
    id: 'poople',
    name: 'Poople',
    url: 'https://poople.io',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: { type: 'UTC_AT', time: '08:00' },
    weight: 1,
  },
  {
    // VERIFY: share format.
    id: 'minute-cryptic',
    name: 'Minute Cryptic',
    url: 'https://www.minutecryptic.com',
    requiresAccount: false,
    completion: 'SHARE_TEXT',
    resetRule: LOCAL_MIDNIGHT,
    weight: 1,
  },
  // neal.fun games: pending which games (docs/games.md open question 2).
];

const byId = new Map(GAMES.map((g) => [g.id, g]));

export function getGame(id: string): GameConfig | undefined {
  return byId.get(id);
}

export function isGameId(id: string): boolean {
  return byId.has(id);
}

/** Position in the catalog, used to return game ids in a stable, catalog order. */
export function gameOrder(id: string): number {
  return GAMES.findIndex((g) => g.id === id);
}

export type PublicGame = Omit<GameConfig, 'weight'>;

/** Strips server-only fields. Everything sent to clients goes through this. */
export function toPublicGame({ weight: _weight, ...rest }: GameConfig): PublicGame {
  return rest;
}
