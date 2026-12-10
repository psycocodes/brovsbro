package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.CompletionSignal.MANUAL
import com.brovsbro.app.data.model.CompletionSignal.SHARE_TEXT
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupSummary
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
        // VERIFY: which crossword (NYT Mini is free; the full NYT Crossword is paywalled).
        Game("crossword", "Crossword", "https://www.nytimes.com/crosswords/game/mini", false, SHARE_TEXT),
        Game("globle", "Globle", "https://globle-game.com", false, SHARE_TEXT),
        Game("worldle", "Worldle", "https://worldle.teuteuf.fr", false, SHARE_TEXT),
        Game("krillion", "Krillion", "https://krillion.io", false, SHARE_TEXT),
        // VERIFY: Noillirk has many clone sites; Wikipedia says it is now "Crowdict".
        Game("noillirk", "Noillirk", "https://crowdict.com", false, SHARE_TEXT),
        // VERIFY: assumed to be Minellion (Minecraft Krillion).
        Game("minemillion", "Minemillion", "https://minellion.io", false, SHARE_TEXT),
        // VERIFY: assumed to be Cutle; several sites use that name.
        Game("cut-the-shape", "Cut the Shape", "https://cutle.net", false, SHARE_TEXT),
        // VERIFY: Poople has several domains; spec also says "neal.fun games".
        Game("poople", "Poople", "https://poople.io", false, SHARE_TEXT),
        Game("minute-cryptic", "Minute Cryptic", "https://www.minutecryptic.com", false, SHARE_TEXT),
        // Free daily challenge needs a GeoGuessr account.
        Game("geoguessr", "GeoGuessr", "https://www.geoguessr.com", true, MANUAL),
    )

    override suspend fun games(): List<Game> = catalog
    override suspend fun game(id: String): Game? = catalog.firstOrNull { it.id == id }
}

class FakeGroupRepository : GroupRepository {
    override suspend fun myGroups(): List<GroupSummary> = listOf(
        GroupSummary("g1", "Hostel 4B", 6, listOf("wordle", "connections", "globle", "krillion"), isClan = true),
        GroupSummary("g2", "Lab partners", 3, listOf("wordle", "minute-cryptic"), isClan = false),
    )
}

class FakeLeaderboardRepository : LeaderboardRepository {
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
