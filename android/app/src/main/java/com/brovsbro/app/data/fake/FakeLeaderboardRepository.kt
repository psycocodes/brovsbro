package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.ClanLeaderboard
import com.brovsbro.app.data.model.ClanLeaderboardEntry
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.model.PlayerLeaderboardEntry
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import kotlinx.coroutines.delay

/**
 * Canned boards in the contract's shapes. Only ordering and shape matter until the backend scores
 * things; numbers are made up (and scale with the period so the tabs visibly change).
 *
 * - [groups], when given, makes [groupBoard] list the real (fake) members of that group.
 * - [auth], when given, puts the signed-in user on the boards. In [players] they sit at rank 57,
 *   outside the default page of 50, so `me` is the only way to show their row.
 * - [clans] includes "Hostel 4B" under the id of the seeded group `g1`, so it is highlighted
 *   when I am in that group.
 */
class FakeLeaderboardRepository(
    private val groups: GroupRepository? = null,
    private val auth: AuthRepository? = null,
    private val latencyMillis: Long = 150,
) : LeaderboardRepository {

    private fun scale(period: Period) = when (period) {
        Period.DAY -> 1
        Period.WEEK -> 5
        Period.ALL -> 30
    }

    private suspend fun simulate() {
        if (latencyMillis > 0) delay(latencyMillis)
    }

    private fun myId() = auth?.session?.value?.user?.id
    private fun myName() = auth?.session?.value?.user?.displayName ?: "You"

    override suspend fun players(period: Period, limit: Int, offset: Int): PlayerLeaderboard {
        simulate()
        val names = listOf("kai", "mohikshit", "letsbecool", "aarav", "riya", "sam", "priya")
        val mine = myId()
        val all = (1..TOTAL_PLAYERS).map { rank ->
            val isMe = mine != null && rank == MY_RANK
            PlayerLeaderboardEntry(
                rank = rank,
                userId = if (isMe) mine.orEmpty() else "fake-$rank",
                displayName = if (isMe) myName() else names.getOrElse(rank - 1) { "player%02d".format(rank) },
                points = (1000 - rank * 14) * scale(period) / 3,
                streakDays = (rank * 7) % 23,
            )
        }
        return PlayerLeaderboard(
            period = period,
            entries = all.drop(offset).take(limit),
            me = mine?.let { id -> all.firstOrNull { it.userId == id } },
        )
    }

    override suspend fun clans(period: Period, limit: Int, offset: Int): ClanLeaderboard {
        simulate()
        val mine = try {
            groups?.myGroups()?.map { it.id }?.toSet().orEmpty()
        } catch (e: GroupException) {
            emptySet()
        }
        val all = listOf(
            Triple("g1", "Hostel 4B", 6),
            Triple("clan-owls", "CSE Night Owls", 9),
            Triple("clan-lab", "Lab Rats", 4),
            Triple("clan-quiz", "Quiz Club", 12),
        ).mapIndexed { index, (id, name, members) ->
            ClanLeaderboardEntry(
                rank = index + 1,
                groupId = id,
                name = name,
                memberCount = members,
                points = (5500 - index * 380) * scale(period) / 30,
                streakDays = 30 - index * 7,
                isMine = id in mine,
            )
        }
        return ClanLeaderboard(period, all.drop(offset).take(limit), me = all.firstOrNull { it.isMine })
    }

    override suspend fun groupBoard(groupId: String, period: Period): PlayerLeaderboard {
        simulate()
        val members = try {
            groups?.detail(groupId)?.members
        } catch (e: GroupException.NotFound) {
            throw LeaderboardException.NotFound()
        } ?: return PlayerLeaderboard(period, emptyList(), me = null)
        val mine = myId()
        val entries = members
            .map { it to (it.displayName.hashCode().and(0xFF) * 4 + (it.doneToday ?: 0) * 10) * scale(period) }
            .sortedByDescending { (_, points) -> points }
            .mapIndexed { index, (member, points) ->
                PlayerLeaderboardEntry(
                    rank = index + 1,
                    userId = if (member.isMe) mine ?: "me" else member.userId,
                    displayName = member.displayName,
                    points = points,
                    streakDays = 1 + (points / scale(period)) % 12,
                )
            }
        return PlayerLeaderboard(period, entries, me = entries.firstOrNull { it.userId == (mine ?: "me") })
    }

    private companion object {
        const val TOTAL_PLAYERS = 60
        const val MY_RANK = 57
    }
}
