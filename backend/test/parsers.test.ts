import { describe, expect, it } from 'vitest';
import { parseShare, type ParsedShare } from '../src/modules/results/parsers/index.js';
import { scoreForSeconds, parseClock, formatClock } from '../src/modules/results/parsers/types.js';
import { SCORING } from '../src/config/scoring.js';

function parsed(gameId: string, text: string): ParsedShare {
  const out = parseShare(gameId, text);
  if (out.kind !== 'parsed') throw new Error(`expected parsed, got ${out.kind}`);
  return out.parsed;
}

describe('wordle', () => {
  const grid = '\n\n⬛🟨⬛⬛⬛\n🟩🟩⬛⬛⬛\n🟩🟩🟩🟩🟩';

  it('parses the number with a thousands separator, guesses and normalises', () => {
    const p = parsed('wordle', `Wordle 1,234 3/6${grid}`);
    expect(p.puzzleNumber).toBe(1234);
    expect(p.puzzleKey).toBe('1234');
    expect(p.rawScore).toMatchObject({ guesses: 3, solved: true, hardMode: false });
    expect(p.normalizedScore).toBe(SCORING.wordle.byGuess[2]);
    expect(p.summary).toBe('3/6');
  });

  it('handles hard mode, no separator and CRLF', () => {
    const p = parsed('wordle', 'Wordle 987 4/6*\r\n\r\n⬜⬜⬜⬜⬜\r\n🟩🟩🟩🟩🟩');
    expect(p.puzzleNumber).toBe(987);
    expect(p.rawScore).toMatchObject({ guesses: 4, hardMode: true });
    expect(p.summary).toBe('4/6*');
  });

  it('scores 1/6 at 100, decreasing to 6/6, and X/6 as a small participation score', () => {
    const scores = [1, 2, 3, 4, 5, 6].map((g) => parsed('wordle', `Wordle 1,000 ${g}/6`).normalizedScore);
    expect(scores[0]).toBe(100);
    for (let i = 1; i < 6; i++) expect(scores[i]!).toBeLessThan(scores[i - 1]!);
    const x = parsed('wordle', 'Wordle 1,000 X/6*');
    expect(x.rawScore).toMatchObject({ guesses: null, solved: false, hardMode: true });
    expect(x.normalizedScore).toBeGreaterThan(0);
    expect(x.normalizedScore).toBeLessThan(scores[5]!);
  });

  it('finds the header when other text surrounds it', () => {
    expect(parsed('wordle', 'my score!! Wordle 1,500 2/6 lol').puzzleNumber).toBe(1500);
  });
});

describe('connections', () => {
  it('parses a perfect game', () => {
    const p = parsed('connections', 'Connections \nPuzzle #912\n🟨🟨🟨🟨\n🟩🟩🟩🟩\n🟦🟦🟦🟦\n🟪🟪🟪🟪');
    expect(p.puzzleNumber).toBe(912);
    expect(p.rawScore).toMatchObject({ solved: true, mistakes: 0, solvedGroups: 4 });
    expect(p.normalizedScore).toBe(100);
    expect(p.summary).toBe('Perfect');
  });

  it('counts mixed rows as mistakes', () => {
    const p = parsed(
      'connections',
      'Connections\nPuzzle #1,048\n🟦🟩🟦🟦\n🟦🟦🟦🟦\n🟨🟨🟩🟨\n🟨🟨🟨🟨\n🟩🟩🟩🟩\n🟪🟪🟪🟪',
    );
    expect(p.puzzleNumber).toBe(1048);
    expect(p.rawScore).toMatchObject({ solved: true, mistakes: 2, solvedGroups: 4 });
    expect(p.rawScore.solveOrder).toEqual(['🟦', '🟨', '🟩', '🟪']);
    expect(p.normalizedScore).toBe(SCORING.connections.byMistakes[2]);
    expect(p.summary).toBe('2 mistakes');
  });

  it('treats four mistakes as a loss with a small participation score', () => {
    const p = parsed(
      'connections',
      'Connections\nPuzzle #500\n🟨🟩🟦🟪\n🟨🟨🟩🟩\n🟦🟦🟪🟪\n🟪🟦🟨🟩\n',
    );
    expect(p.rawScore).toMatchObject({ solved: false, mistakes: 4, solvedGroups: 0 });
    expect(p.normalizedScore).toBe(SCORING.connections.fail);
  });

  it('does not accept a bare header without a grid', () => {
    expect(parseShare('connections', 'Connections\nPuzzle #12').kind).toBe('unparseable');
  });
});

describe('globle', () => {
  it('parses a dated header and counts the squares', () => {
    const p = parsed('globle', '🌎 Dec 11, 2026 🌎\n🔥 3 | Avg. Guesses: 5.2\n🟥🟧🟧🟨🟩\nhttps://globle-game.com');
    expect(p.puzzleDate).toBe('2026-12-11');
    expect(p.puzzleKey).toBe('2026-12-11');
    expect(p.rawScore).toMatchObject({ guesses: 5 });
    expect(p.normalizedScore).toBe(100 - 4 * SCORING.globle.perExtraGuess);
  });

  it('falls back to "N tries" and never scores below the floor', () => {
    const p = parsed('globle', 'Globle - played in 40 tries');
    expect(p.rawScore).toMatchObject({ guesses: 40 });
    expect(p.puzzleDate).toBeNull();
    expect(p.normalizedScore).toBe(SCORING.globle.floor);
  });

  it('rejects text without a guess count', () => {
    expect(parseShare('globle', 'Globle is fun').kind).toBe('unparseable');
  });
});

describe('worldle', () => {
  it('parses number, guesses and ignores the date and percent', () => {
    const p = parsed(
      'worldle',
      '#Worldle #1780 (05.12.2026) 3/6 (100%)\n⬛⬛⬛⬛🟩↗️\n🟩🟩🟩🟩🟨↙️\n🟩🟩🟩🟩🟩🎉\nhttps://worldle.teuteuf.fr',
    );
    expect(p.puzzleNumber).toBe(1780);
    expect(p.rawScore).toMatchObject({ guesses: 3, solved: true });
    expect(p.normalizedScore).toBe(SCORING.worldle.byGuess[2]);
  });

  it('parses X/6 and a bare "#Worldle #N X/6"', () => {
    const p = parsed('worldle', '#Worldle #1,001 X/6');
    expect(p.puzzleNumber).toBe(1001);
    expect(p.rawScore).toMatchObject({ solved: false, guesses: null });
    expect(p.normalizedScore).toBe(SCORING.worldle.fail);
  });
});

describe('nyt mini', () => {
  it('parses the sentence with a date and a time', () => {
    const p = parsed(
      'nyt-mini',
      'I solved the 12/11/2026 New York Times Mini Crossword in 0:42! https://www.nytimes.com/crosswords/game/mini',
    );
    expect(p.puzzleDate).toBe('2026-12-11');
    expect(p.rawScore).toMatchObject({ seconds: 42, time: '0:42' });
    expect(p.normalizedScore).toBe(scoreForSeconds(42, SCORING.nytMini));
    expect(p.summary).toBe('0:42');
  });

  it('accepts a time without a date, and a bare time when submitted for this game', () => {
    expect(parsed('nyt-mini', 'I solved the Mini Crossword in 1:05!').puzzleDate).toBeNull();
    expect(parsed('nyt-mini', '0:42').rawScore).toMatchObject({ seconds: 42 });
  });

  it('is faster = better and monotonic', () => {
    const s = (sec: number) => scoreForSeconds(sec, SCORING.nytMini);
    expect(s(10)).toBe(100);
    expect(s(30)).toBeGreaterThan(s(60));
    expect(s(60)).toBeGreaterThan(s(120));
    expect(s(100000)).toBe(SCORING.nytMini.floor);
  });
});

describe('nyt crossword', () => {
  it('parses an hours time', () => {
    const p = parsed('nyt-crossword', 'I solved the Friday NYT Crossword in 1:02:03! https://www.nytimes.com/crosswords');
    expect(p.rawScore).toMatchObject({ seconds: 3723, time: '1:02:03' });
    expect(p.normalizedScore).toBe(scoreForSeconds(3723, SCORING.nytCrossword));
  });

  it('reads a long-form date', () => {
    const p = parsed('nyt-crossword', 'I solved the Thursday, December 10, 2026 New York Times Crossword in 14:20!');
    expect(p.puzzleDate).toBe('2026-12-10');
    expect(p.rawScore).toMatchObject({ seconds: 860 });
  });
});

describe('cross-game detection', () => {
  it('flags another game\'s text as wrong_game', () => {
    expect(parseShare('connections', 'Wordle 1,234 3/6\n🟩🟩🟩🟩🟩').kind).toBe('wrong_game');
    expect(parseShare('krillion', 'Wordle 1,234 3/6').kind).toBe('wrong_game');
    expect(parseShare('nyt-mini', 'I solved the Friday NYT Crossword in 12:34!').kind).toBe('wrong_game');
    expect(parseShare('nyt-crossword', 'I solved the Mini Crossword in 0:30!').kind).toBe('wrong_game');
  });

  it('does not confuse Wordle and Worldle', () => {
    expect(parseShare('wordle', '#Worldle #1780 3/6').kind).toBe('wrong_game');
    expect(parseShare('worldle', 'Wordle 1,234 3/6').kind).toBe('wrong_game');
  });

  it('does not call a bare time another game', () => {
    expect(parseShare('krillion', 'Krillion 7/7 in 1:23').kind).toBe('parsed');
  });
});

describe('generic fallback', () => {
  it('accepts any non-blank text with participation credit', () => {
    const p = parsed('krillion', 'Krillion #12\nI scored 5/7 in 1:23\n🟩🟩🟨⬛🟩');
    expect(p.normalizedScore).toBe(SCORING.genericParticipation);
    expect(p.puzzleKey).toBeNull();
    expect(p.rawScore).toMatchObject({ generic: true, seconds: 83, ratio: [5, 7] });
  });

  it('rejects blank text', () => {
    expect(parseShare('poople', '   \n ').kind).toBe('unparseable');
  });
});

describe('a known game with garbage text', () => {
  it('is unparseable', () => {
    expect(parseShare('wordle', 'hello there').kind).toBe('unparseable');
    expect(parseShare('wordle', '').kind).toBe('unparseable');
  });
});

describe('clock helpers', () => {
  it('round-trips', () => {
    expect(parseClock('1:02:03')).toBe(3723);
    expect(parseClock('0:42')).toBe(42);
    expect(parseClock('0:75')).toBeNull();
    expect(formatClock(3723)).toBe('1:02:03');
    expect(formatClock(42)).toBe('0:42');
  });
});
