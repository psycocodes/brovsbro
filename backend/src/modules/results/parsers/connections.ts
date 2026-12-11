import { SCORING } from '../../../config/scoring.js';
import { parseNumber, type GameParser } from './types.js';

/**
 * NYT Connections. Format (matches NYT's share output; verified from public reproductions):
 *
 *   Connections
 *   Puzzle #912
 *   (one row of four coloured squares per guess: yellow, green, blue, purple)
 *
 * A row of four identical squares is a solved group; a mixed row is a mistake. Four mistakes ends
 * the game with fewer than four groups solved (a loss). Solving order is kept in `solveOrder`.
 */
const HEADER = /\bConnections\b[\s\S]*?\bPuzzle\s*#\s*(\d[\d,.]*)/i;
const SQUARES = new Set(['🟨', '🟩', '🟦', '🟪']);

export const connectionsParser: GameParser = {
  gameIds: ['connections'],
  parse(text) {
    const m = HEADER.exec(text);
    if (!m) return null;
    const puzzleNumber = parseNumber(m[1]!);
    if (puzzleNumber === null) return null;

    const rows: string[][] = [];
    for (const line of text.split(/\r?\n/)) {
      const cells = Array.from(line.trim());
      if (cells.length === 4 && cells.every((c) => SQUARES.has(c))) rows.push(cells);
    }
    if (rows.length === 0) return null; // header alone is not a result

    const solveOrder: string[] = [];
    let mistakes = 0;
    for (const row of rows) {
      if (new Set(row).size === 1) {
        if (!solveOrder.includes(row[0]!)) solveOrder.push(row[0]!);
      } else mistakes++;
    }
    const solvedGroups = solveOrder.length;
    const solved = solvedGroups === 4;
    const t = SCORING.connections;
    return {
      puzzleNumber,
      puzzleDate: null,
      puzzleKey: String(puzzleNumber),
      rawScore: { solved, solvedGroups, mistakes, guesses: rows.length, solveOrder },
      normalizedScore: solved ? (t.byMistakes[Math.min(mistakes, t.byMistakes.length - 1)] ?? t.fail) : t.fail,
      summary: solved ? (mistakes === 0 ? 'Perfect' : `${mistakes} mistake${mistakes === 1 ? '' : 's'}`) : `${solvedGroups}/4 groups`,
    };
  },
};
