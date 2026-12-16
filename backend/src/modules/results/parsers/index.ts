import { connectionsParser } from './connections.js';
import { globleParser } from './globle.js';
import { parseGeneric } from './generic.js';
import { krillionParser } from './krillion.js';
import { nytCrosswordParser } from './nytCrossword.js';
import { nytMiniParser } from './nytMini.js';
import type { GameParser, ParsedShare } from './types.js';
import { wordleParser } from './wordle.js';
import { worldleParser } from './worldle.js';

export type { ParsedShare } from './types.js';

/** Per-game parsers. A game id with no entry here uses the generic fallback. */
export const PARSERS: readonly GameParser[] = [
  wordleParser,
  connectionsParser,
  globleParser,
  worldleParser,
  krillionParser,
  nytMiniParser,
  nytCrosswordParser,
];

const byGame = new Map(PARSERS.flatMap((p) => p.gameIds.map((id) => [id, p] as const)));

export type ParseOutcome =
  | { kind: 'parsed'; parsed: ParsedShare }
  /** The text is recognisably another game's share (e.g. Wordle text sent as Connections). */
  | { kind: 'wrong_game'; detectedGameId: string }
  | { kind: 'unparseable' };

/** Parses `text` as `gameId`'s share text. Pure; no clock, no DB. */
export function parseShare(gameId: string, text: string): ParseOutcome {
  const own = byGame.get(gameId);
  if (own) {
    const parsed = own.parse(text, true);
    if (parsed) return { kind: 'parsed', parsed };
  }
  // Does it clearly belong to another game we know how to parse?
  for (const other of PARSERS) {
    if (other === own) continue;
    if (other.parse(text, false)) return { kind: 'wrong_game', detectedGameId: other.gameIds[0]! };
  }
  if (own) return { kind: 'unparseable' };
  const parsed = parseGeneric(text);
  return parsed ? { kind: 'parsed', parsed } : { kind: 'unparseable' };
}
