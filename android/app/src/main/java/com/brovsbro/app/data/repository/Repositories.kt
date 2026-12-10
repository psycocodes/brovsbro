package com.brovsbro.app.data.repository

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.LeaderboardEntry
import kotlinx.coroutines.flow.StateFlow

/** Catalog of games and their per-game config. Source of truth: backend. */
interface GameRepository {
    suspend fun games(): List<Game>
    suspend fun game(id: String): Game?
}

interface GroupRepository {
    suspend fun myGroups(): List<GroupSummary>
}

interface LeaderboardRepository {
    suspend fun globalPlayers(): List<LeaderboardEntry>
    suspend fun clans(): List<LeaderboardEntry>
}

interface ResultRepository {
    /** Game ids the current user has finished today. Drives chat unlock in the UI. */
    val completedToday: StateFlow<Set<String>>

    /** Sends the captured share text to the backend, which parses and scores it. */
    suspend fun submit(result: CapturedResult)
}
