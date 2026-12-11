package com.brovsbro.app.data.model

/**
 * Leaderboard models, following `backend/api/openapi.yaml`: `Period`, `PlayerLeaderboard`
 * (`{period, entries, me}`), `ClanLeaderboard` (`{period, entries}`). Points and streaks are
 * computed by the backend; the client only displays them.
 */

/** Wire values are lowercase (`day` / `week` / `all`). `day` and `week` are UTC windows. */
enum class Period(val apiValue: String) {
    DAY("day"),
    WEEK("week"),
    ALL("all"),
}

data class PlayerLeaderboardEntry(
    val rank: Int,
    val userId: String,
    val displayName: String,
    val points: Int,
    val streakDays: Int,
)

/** [me] is the caller's own row even when it is outside [entries]; null if unranked. */
data class PlayerLeaderboard(
    val period: Period,
    val entries: List<PlayerLeaderboardEntry>,
    val me: PlayerLeaderboardEntry?,
)

data class ClanLeaderboardEntry(
    val rank: Int,
    val groupId: String,
    val name: String,
    val memberCount: Int,
    val points: Int,
    val streakDays: Int,
)

/** No `me` in the contract: the client marks the clans of groups I am in by [ClanLeaderboardEntry.groupId]. */
data class ClanLeaderboard(
    val period: Period,
    val entries: List<ClanLeaderboardEntry>,
)

/** Typed leaderboard failures; real API repos map HTTP errors onto these. */
sealed class LeaderboardException(message: String) : Exception(message) {
    /** 404 on `/groups/{id}/leaderboard`: the group is gone or I am not in it. */
    class NotFound : LeaderboardException("Group not found")

    class Network : LeaderboardException("Network error")
}
