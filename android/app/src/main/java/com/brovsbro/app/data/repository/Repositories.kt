package com.brovsbro.app.data.repository

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.GroupTodayProgress
import com.brovsbro.app.data.model.ClanLeaderboard
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.model.SubmitOutcome
import kotlinx.coroutines.flow.StateFlow

/** Catalog of games and their per-game config. Source of truth: backend. */
interface GameRepository {
    suspend fun games(): List<Game>
    suspend fun game(id: String): Game?
}

/**
 * Groups and clans. All suspend functions throw [com.brovsbro.app.data.model.GroupException]
 * subtypes on expected failures.
 */
interface GroupRepository {
    /** `GET /groups` */
    suspend fun myGroups(): List<GroupSummary>

    /** `POST /groups {name, gameIds}`: the caller becomes creator and first member. */
    suspend fun create(name: String, gameIds: List<String>): GroupDetail

    /** `POST /groups/join {inviteCode}`: idempotent if already a member. */
    suspend fun join(inviteCode: String): GroupDetail

    /** `GET /groups/{id}` */
    suspend fun detail(groupId: String): GroupDetail

    /** `GET /groups/{id}/today`: one row per group game. */
    suspend fun today(groupId: String): List<GroupTodayProgress>

    /** `PATCH /groups/{id}`: creator only; null fields stay unchanged. */
    suspend fun update(
        groupId: String,
        name: String? = null,
        gameIds: List<String>? = null,
        isClan: Boolean? = null,
    ): GroupDetail

    /** Leaves the group (non-creators only). */
    suspend fun leave(groupId: String)
}

/**
 * Leaderboards (`GET /leaderboards/players`, `/leaderboards/clans`, `/groups/{id}/leaderboard`).
 * Ranking, points and streaks are the backend's; `limit`/`offset` page the entries (default 50).
 * Throws [com.brovsbro.app.data.model.LeaderboardException] on expected failures.
 */
interface LeaderboardRepository {
    suspend fun players(period: Period, limit: Int = 50, offset: Int = 0): PlayerLeaderboard

    suspend fun clans(period: Period, limit: Int = 50, offset: Int = 0): ClanLeaderboard

    /** My group's members ranked for [period]. */
    suspend fun groupBoard(groupId: String, period: Period = Period.ALL): PlayerLeaderboard
}

interface ResultRepository {
    /** Game ids the current user has finished today. Drives chat unlock in the UI. */
    val completedToday: StateFlow<Set<String>>

    /**
     * Sends the captured share text to the backend, which parses and scores it. Returns what happened;
     * a result the server read but did not count throws [com.brovsbro.app.data.model.ResultException.Rejected].
     */
    suspend fun submit(result: CapturedResult): SubmitOutcome

    /** Re-reads [completedToday] from the backend (`GET /results/today`). No-op for in-memory fakes; never throws. */
    suspend fun refresh() {}
}
