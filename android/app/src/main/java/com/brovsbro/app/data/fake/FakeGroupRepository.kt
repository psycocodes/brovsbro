package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.GroupMember
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.GroupTodayProgress
import com.brovsbro.app.data.model.MAX_GROUP_NAME_LENGTH
import com.brovsbro.app.data.model.normalizeInviteCode
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Mutable in-memory groups for running the UI without a backend.
 *
 * Seed data (invite codes): "Hostel 4B" `H4B7KQ` (clan, someone else created it),
 * "Lab partners" `LAB2XZ` (I created it), and "Night Owls" `OWL9PN` which I am NOT in yet,
 * so joining with that code works. Unknown codes throw [GroupException.InvalidInviteCode].
 *
 * Today's progress for the current user follows [results]`.completedToday`; the other members'
 * progress is canned. This is fake data only: real totals and bonuses come from the backend.
 */
class FakeGroupRepository(
    private val auth: AuthRepository,
    private val results: ResultRepository,
    private val latencyMillis: Long = 250,
    private val newInviteCode: () -> String = ::randomInviteCode,
) : GroupRepository {

    private class Member(val userId: String, val displayName: String, val doneGames: Set<String>)

    private class Group(
        val id: String,
        var name: String,
        val creatorId: String,
        val inviteCode: String,
        var gameIds: List<String>,
        var isClan: Boolean,
        val members: MutableList<Member>,
    )

    private val mutex = Mutex()
    private var nextId = 100

    private val groups = mutableListOf(
        Group(
            "g1", "Hostel 4B", "kai", "H4B7KQ",
            listOf("wordle", "connections", "globle", "krillion"), isClan = true,
            members = mutableListOf(
                Member(ME, "", emptySet()),
                Member("kai", "kai", setOf("wordle", "connections", "globle")),
                Member("mohikshit", "mohikshit", setOf("wordle", "connections")),
                Member("letsbecool", "letsbecool", setOf("wordle")),
                Member("aarav", "aarav", setOf("wordle", "connections", "globle", "krillion")),
                Member("riya", "riya", emptySet()),
            ),
        ),
        Group(
            "g2", "Lab partners", ME, "LAB2XZ",
            listOf("wordle", "minute-cryptic"), isClan = false,
            members = mutableListOf(
                Member(ME, "", emptySet()),
                Member("sam", "sam", setOf("wordle")),
                Member("priya", "priya", setOf("wordle", "minute-cryptic")),
            ),
        ),
        // Not joined: lets you try "Join with code".
        Group(
            "g3", "Night Owls", "dev", "OWL9PN",
            listOf("wordle", "connections"), isClan = false,
            members = mutableListOf(
                Member("dev", "dev", setOf("wordle")),
                Member("ana", "ana", setOf("wordle", "connections")),
                Member("joe", "joe", emptySet()),
            ),
        ),
    )

    private suspend fun simulate() {
        if (latencyMillis > 0) delay(latencyMillis)
    }

    private fun myName(): String = auth.session.value?.user?.displayName ?: "You"

    private fun Group.hasMe() = members.any { it.userId == ME }

    private fun Group.doneGamesOf(m: Member): Set<String> =
        if (m.userId == ME) results.completedToday.value else m.doneGames

    private fun Group.toDetail() = GroupDetail(
        id = id,
        name = name,
        members = members.map { m ->
            GroupMember(
                userId = m.userId,
                displayName = if (m.userId == ME) myName() else m.displayName,
                doneToday = gameIds.count { it in doneGamesOf(m) },
                isCreator = m.userId == creatorId,
                isMe = m.userId == ME,
            )
        },
        inviteCode = inviteCode,
        gameIds = gameIds,
        isClan = isClan,
        createdByMe = creatorId == ME,
    )

    private fun find(groupId: String): Group =
        groups.firstOrNull { it.id == groupId && it.hasMe() } ?: throw GroupException.NotFound()

    override suspend fun myGroups(): List<GroupSummary> {
        simulate()
        return mutex.withLock { groups.filter { it.hasMe() }.map { it.toDetail().toSummary() } }
    }

    override suspend fun create(name: String, gameIds: List<String>): GroupDetail {
        simulate()
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_GROUP_NAME_LENGTH) throw GroupException.InvalidName()
        if (gameIds.isEmpty()) throw GroupException.NoGames()
        return mutex.withLock {
            var code = newInviteCode()
            while (groups.any { it.inviteCode == code }) code = newInviteCode()
            val group = Group(
                id = "g${nextId++}",
                name = trimmed,
                creatorId = ME,
                inviteCode = code,
                gameIds = gameIds.distinct(),
                isClan = false,
                members = mutableListOf(Member(ME, "", emptySet())),
            )
            groups += group
            group.toDetail()
        }
    }

    override suspend fun join(inviteCode: String): GroupDetail {
        simulate()
        val code = normalizeInviteCode(inviteCode)
        return mutex.withLock {
            val group = groups.firstOrNull { it.inviteCode == code } ?: throw GroupException.InvalidInviteCode()
            if (!group.hasMe()) group.members += Member(ME, "", emptySet())
            group.toDetail()
        }
    }

    override suspend fun detail(groupId: String): GroupDetail {
        simulate()
        return mutex.withLock { find(groupId).toDetail() }
    }

    override suspend fun today(groupId: String): List<GroupTodayProgress> {
        simulate()
        return mutex.withLock {
            val group = find(groupId)
            group.gameIds.map { gameId ->
                GroupTodayProgress(
                    gameId = gameId,
                    done = gameId in results.completedToday.value,
                    membersDone = group.members.count { gameId in group.doneGamesOf(it) },
                    membersTotal = group.members.size,
                )
            }
        }
    }

    override suspend fun update(
        groupId: String,
        name: String?,
        gameIds: List<String>?,
        isClan: Boolean?,
    ): GroupDetail {
        simulate()
        return mutex.withLock {
            val group = find(groupId)
            if (group.creatorId != ME) throw GroupException.NotCreator()
            if (name != null) {
                val trimmed = name.trim()
                if (trimmed.isEmpty() || trimmed.length > MAX_GROUP_NAME_LENGTH) throw GroupException.InvalidName()
            }
            if (gameIds != null && gameIds.isEmpty()) throw GroupException.NoGames()
            name?.let { group.name = it.trim() }
            gameIds?.let { group.gameIds = it.distinct() }
            isClan?.let { group.isClan = it }
            group.toDetail()
        }
    }

    override suspend fun leave(groupId: String) {
        simulate()
        mutex.withLock {
            val group = find(groupId)
            if (group.creatorId == ME) throw GroupException.CreatorCannotLeave()
            group.members.removeAll { it.userId == ME }
        }
    }

    private companion object {
        /** Sentinel for "the signed-in user" so seeded data does not depend on who signs in. */
        const val ME = "me"
    }
}

private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

internal fun randomInviteCode(): String = (1..6).map { CODE_ALPHABET.random() }.joinToString("")
