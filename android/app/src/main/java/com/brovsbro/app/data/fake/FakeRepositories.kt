package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.CompletionSignal.SHARE_TEXT
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.LeaderboardEntry
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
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

/** [groups], when given, makes [groupBoard] list the real (fake) members of that group. */
class FakeLeaderboardRepository(private val groups: GroupRepository? = null) : LeaderboardRepository {
    override suspend fun groupBoard(groupId: String): List<LeaderboardEntry> {
        val members = groups?.detail(groupId)?.members ?: return emptyList()
        // Canned numbers: only the ordering/shape matters until the backend scores things.
        return members
            .map { it to (it.displayName.hashCode().and(0xFF) * 4 + it.doneToday * 10) }
            .sortedByDescending { (_, points) -> points }
            .mapIndexed { index, (member, points) ->
                LeaderboardEntry(index + 1, member.displayName, points, streakDays = 1 + points % 12)
            }
    }

    override suspend fun globalPlayers(): List<LeaderboardEntry> = listOf(
        LeaderboardEntry(1, "kai", 1240, 21),
        LeaderboardEntry(2, "mohikshit", 1185, 9),
        LeaderboardEntry(3, "letsbecool", 1102, 14),
    )

    override suspend fun clans(): List<LeaderboardEntry> = listOf(
        LeaderboardEntry(1, "Hostel 4B", 5480, 30),
        LeaderboardEntry(2, "CSE Night Owls", 5012, 12),
    )
}

class FakeResultRepository : ResultRepository {
    private val completed = MutableStateFlow<Set<String>>(emptySet())
    override val completedToday: StateFlow<Set<String>> = completed.asStateFlow()

    override suspend fun submit(result: CapturedResult) {
        completed.update { it + result.gameId }
    }
}
