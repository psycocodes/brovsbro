package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.ClanLeaderboard
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.repository.LeaderboardRepository

/** Leaderboards over REST; ranking, points and streaks are the backend's. */
class RemoteLeaderboardRepository(private val api: BroVsBroApi) : LeaderboardRepository {

    override suspend fun players(period: Period, limit: Int, offset: Int): PlayerLeaderboard =
        call { api.getPlayerLeaderboard(period.apiValue, limit, offset) }.toDomain(period)

    override suspend fun clans(period: Period, limit: Int, offset: Int): ClanLeaderboard =
        call { api.getClanLeaderboard(period.apiValue, limit, offset) }.toDomain(period)

    override suspend fun groupBoard(groupId: String, period: Period): PlayerLeaderboard =
        call { api.getGroupLeaderboard(groupId, period.apiValue) }.toDomain(period)

    private suspend fun <T> call(block: suspend () -> T): T = try {
        apiCall(block)
    } catch (e: ApiException) {
        throw e.toLeaderboardException()
    }
}
