package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.CompletionSignal.SHARE_TEXT
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory fakes so the UI runs before the backend exists.
 * Game URLs/signals mirror docs/games.md; entries marked VERIFY are unconfirmed there.
 */
class FakeGameRepository : GameRepository {
    private val catalog = listOf(
        Game("wordle", "Wordle", "https://www.nytimes.com/games/wordle/index.html", false, SHARE_TEXT),
        Game("connections", "Connections", "https://www.nytimes.com/games/connections", false, SHARE_TEXT),
        Game("nyt-mini", "NYT Mini", "https://www.nytimes.com/crosswords/game/mini", false, SHARE_TEXT),
        // Needs an NYT Games subscription.
        // VERIFY: exact daily URL
        Game("nyt-crossword", "NYT Crossword", "https://www.nytimes.com/crosswords", true, SHARE_TEXT),
        Game("globle", "Globle", "https://globle-game.com", false, SHARE_TEXT),
        Game("worldle", "Worldle", "https://worldle.teuteuf.fr", false, SHARE_TEXT),
        // VERIFY: share format and reset time (site itself is confirmed).
        Game("krillion", "Krillion", "https://krillion.io", false, SHARE_TEXT),
        // VERIFY: Noillirk has many clone sites; Wikipedia says it is now "Crowdict".
        Game("noillirk", "Noillirk", "https://crowdict.com", false, SHARE_TEXT),
        Game("minellion", "Minellion", "https://minellion.io", false, SHARE_TEXT),
        // VERIFY: unknown which game/site (asked Mohikshit); cutle.net is only a guess.
        Game("cut-the-shape", "Cut the Shape", "https://cutle.net", false, SHARE_TEXT),
        // VERIFY: Poople has several domains.
        Game("poople", "Poople", "https://poople.io", false, SHARE_TEXT),
        // neal.fun games: pending which games.
        Game("minute-cryptic", "Minute Cryptic", "https://www.minutecryptic.com", false, SHARE_TEXT),
    )

    override suspend fun games(): List<Game> = catalog
    override suspend fun game(id: String): Game? = catalog.firstOrNull { it.id == id }
}

class FakeResultRepository : ResultRepository {
    private val completed = MutableStateFlow<Set<String>>(emptySet())
    override val completedToday: StateFlow<Set<String>> = completed.asStateFlow()

    override suspend fun submit(result: CapturedResult): SubmitOutcome {
        val duplicate = result.gameId in completed.value
        completed.update { it + result.gameId }
        // The fake does no scoring.
        return SubmitOutcome.Accepted(score = null, duplicate = duplicate, chatUnlocked = true)
    }
}
