package com.brovsbro.app.game

import com.brovsbro.app.data.fake.FakeGameRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTextGameMatcherTest {

    private val matcher = ShareTextGameMatcher(runBlocking { FakeGameRepository().games() })

    private fun ids(text: String) = matcher.match(text).map { it.gameId }

    private fun only(text: String): GameMatch {
        val matches = matcher.match(text)
        assertEquals("expected exactly one match for: $text but got $matches", 1, matches.size)
        return matches.single()
    }

    @Test
    fun `wordle share with thousands separator`() {
        val text = "Wordle 1,234 3/6\n\n🟨⬜⬜⬜⬜\n🟩🟩⬜🟩⬜\n🟩🟩🟩🟩🟩"
        assertEquals(GameMatch("wordle", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `wordle failed and hard mode`() {
        assertEquals("wordle", only("Wordle 987 X/6*\n\n⬛⬛🟨⬛⬛\n🟩🟩🟩🟩⬛").gameId)
        assertEquals("wordle", only("Wordle 1,100 4/6*\n\n⬛🟨⬛⬛⬛\n🟩🟩🟩🟩🟩").gameId)
    }

    @Test
    fun `wordle share with trailing url still matches wordle only`() {
        val text = "Wordle 1,500 2/6\n\n🟩⬛⬛⬛⬛\n🟩🟩🟩🟩🟩\nhttps://www.nytimes.com/games/wordle/index.html"
        val matches = matcher.match(text)
        assertEquals(listOf(GameMatch("wordle", MatchConfidence.HIGH)), matches)
    }

    @Test
    fun `connections share`() {
        val text = "Connections\nPuzzle #612\n🟨🟨🟨🟨\n🟩🟩🟩🟩\n🟦🟦🟦🟦\n🟪🟪🟪🟪"
        assertEquals(GameMatch("connections", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `connections share with windows line endings and puzzle number separator`() {
        val text = "Connections\r\nPuzzle #1,024\r\n🟦🟩🟨🟦\r\n🟪🟪🟪🟪"
        assertEquals("connections", only(text).gameId)
    }

    @Test
    fun `the word connections alone does not match`() {
        assertTrue(ids("Connections are hard today, anyone got the purple one?").isEmpty())
    }

    @Test
    fun `worldle share`() {
        val text = "#Worldle #1342 (11/12/2026) 3/6 (100%)\n🟩🟩🟩🟩🟨↗️\n🟩🟩🟩🟩🟩🎉\n\nhttps://worldle.teuteuf.fr"
        assertEquals(GameMatch("worldle", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `worldle is not mistaken for wordle`() {
        assertTrue("wordle" !in ids("#Worldle #1342 3/6"))
        assertTrue("worldle" !in ids("Wordle 1,234 3/6"))
    }

    @Test
    fun `globle share`() {
        val text = "🌎 Dec 11, 2026 🌎\n🔥 2 | Avg. Guesses: 4.64\n🟥🟥🟧🟨🟩\n\nhttps://globle-game.com"
        assertEquals(GameMatch("globle", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `globle stats without the globe emoji falls back to url`() {
        val matches = matcher.match("🔥 2 | Avg. Guesses: 4.64\nhttps://globle-game.com")
        assertEquals(listOf(GameMatch("globle", MatchConfidence.MEDIUM)), matches)
    }

    @Test
    fun `nyt mini share`() {
        val text = "I solved the Mini in 0:32! https://www.nytimes.com/crosswords/game/mini"
        // Mini line has no "crossword" word, so only the URL signal fires and it must pick the mini, not the crossword.
        assertEquals(GameMatch("nyt-mini", MatchConfidence.MEDIUM), only(text))
    }

    @Test
    fun `nyt mini share with crossword wording`() {
        val text = "I solved the 12/11/2026 New York Times Mini Crossword in 0:32\nhttps://www.nytimes.com/crosswords/game/mini"
        assertEquals(GameMatch("nyt-mini", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `nyt daily crossword share`() {
        val text = "I solved the New York Times Daily Crossword in 14:05\nhttps://www.nytimes.com/crosswords"
        assertEquals(GameMatch("nyt-crossword", MatchConfidence.HIGH), only(text))
    }

    @Test
    fun `nyt url alone picks the most specific game`() {
        assertEquals(listOf("connections"), ids("https://www.nytimes.com/games/connections"))
        assertEquals(listOf("wordle"), ids("nytimes.com/games/wordle"))
        assertEquals(listOf("nyt-crossword"), ids("https://www.nytimes.com/crosswords/game/daily/2026/12/11"))
    }

    @Test
    fun `url on a nyt page that is not a catalog game does not match`() {
        assertTrue(ids("https://www.nytimes.com/2026/12/11/world/news.html").isEmpty())
        assertTrue(ids("https://www.nytimes.com/games/spelling-bee").isEmpty())
    }

    @Test
    fun `krillion real share`() {
        val match = only("Krillion #154 🦐\n355\n\n🦑🦑🐟🐟🏮🐟🦑")
        assertEquals(GameMatch("krillion", MatchConfidence.HIGH), match)
    }

    @Test
    fun `krillion host mention`() {
        val text = "Krillion 11 Dec\nI beat 83% of players\n🟩🟩🟨🟩🟩🟥🟩\nkrillion.io"
        val match = only(text)
        assertEquals("krillion", match.gameId)
    }

    @Test
    fun `krillion subdomain and path`() {
        assertEquals(listOf("krillion"), ids("play at https://app.krillion.io/daily?ref=share"))
    }

    @Test
    fun `host lookalikes do not match`() {
        assertTrue(ids("see notkrillion.io and evilkrillion.io/x").isEmpty())
    }

    @Test
    fun `minellion and poople by name or host`() {
        assertEquals(listOf("minellion"), ids("Minellion daily 🟩🟩🟩 https://minellion.io"))
        assertEquals(listOf("poople"), ids("Poople 💩 #88 spoiler-free\n⬜⬜🟫🟫"))
    }

    @Test
    fun `minute cryptic`() {
        assertEquals(listOf("minute-cryptic"), ids("Minute Cryptic - solved in 2:14 with 1 hint\nminutecryptic.com"))
    }

    @Test
    fun `format and url for the same game collapse to one high match`() {
        val text = "Wordle 1,234 3/6\n🟩🟩🟩🟩🟩\nhttps://www.nytimes.com/games/wordle"
        assertEquals(listOf(GameMatch("wordle", MatchConfidence.HIGH)), matcher.match(text))
    }

    @Test
    fun `two games in one text are both returned and high confidence sorts first`() {
        val text = "Wordle 1,234 3/6\n🟩🟩🟩🟩🟩\n\nalso did https://globle-game.com"
        val matches = matcher.match(text)
        assertEquals(listOf("wordle", "globle"), matches.map { it.gameId })
        assertEquals(MatchConfidence.HIGH, matches[0].confidence)
        assertEquals(MatchConfidence.MEDIUM, matches[1].confidence)
    }

    @Test
    fun `unknown and blank text return no match`() {
        assertTrue(ids("").isEmpty())
        assertTrue(ids("   \n").isEmpty())
        assertTrue(ids("lol see you at dinner").isEmpty())
        assertTrue(ids("Spelling Bee\nPangram! 🐝 Genius").isEmpty())
        assertTrue(ids("3/6 🟩🟩🟩🟩🟩").isEmpty())
    }

    @Test
    fun `games missing from the catalog never match`() {
        val small = ShareTextGameMatcher(runBlocking { FakeGameRepository().games() }.filter { it.id == "globle" })
        assertTrue(small.match("Wordle 1,234 3/6").isEmpty())
    }
}
