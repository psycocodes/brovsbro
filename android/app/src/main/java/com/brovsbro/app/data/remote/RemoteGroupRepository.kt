package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.GroupTodayProgress
import com.brovsbro.app.data.model.MAX_GROUP_NAME_LENGTH
import com.brovsbro.app.data.model.normalizeInviteCode
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.GroupRepository

/** Groups and clans over REST. [auth] supplies the signed-in user id for `isMe` / `createdByMe`. */
class RemoteGroupRepository(
    private val api: BroVsBroApi,
    private val auth: AuthRepository,
) : GroupRepository {

    private fun myId() = auth.session.value?.user?.id

    override suspend fun myGroups(): List<GroupSummary> =
        call(GroupOp.LIST) { api.listMyGroups() }.map { it.toDomain() }

    override suspend fun create(name: String, gameIds: List<String>): GroupDetail {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_GROUP_NAME_LENGTH) throw GroupException.InvalidName()
        if (gameIds.isEmpty()) throw GroupException.NoGames()
        return call(GroupOp.CREATE) { api.createGroup(CreateGroupRequest(trimmed, gameIds.distinct())) }.toDomain(myId())
    }

    override suspend fun join(inviteCode: String): GroupDetail {
        val code = normalizeInviteCode(inviteCode)
        if (code.isEmpty()) throw GroupException.InvalidInviteCode()
        return call(GroupOp.JOIN) { api.joinGroup(JoinGroupRequest(code)) }.toDomain(myId())
    }

    override suspend fun detail(groupId: String): GroupDetail =
        call(GroupOp.DETAIL) { api.getGroup(groupId) }.toDomain(myId())

    override suspend fun today(groupId: String): List<GroupTodayProgress> =
        call(GroupOp.TODAY) { api.getGroupToday(groupId) }.map { it.toDomain() }

    override suspend fun update(
        groupId: String,
        name: String?,
        gameIds: List<String>?,
        isClan: Boolean?,
    ): GroupDetail {
        val trimmed = name?.trim()
        if (trimmed != null && (trimmed.isEmpty() || trimmed.length > MAX_GROUP_NAME_LENGTH)) throw GroupException.InvalidName()
        if (gameIds != null && gameIds.isEmpty()) throw GroupException.NoGames()
        val body = UpdateGroupRequest(name = trimmed, isClan = isClan, gameIds = gameIds?.distinct())
        return call(GroupOp.UPDATE) { api.updateGroup(groupId, body) }.toDomain(myId())
    }

    /** The contract has no leave endpoint yet (README: "leaving or removing members: not decided"). */
    override suspend fun leave(groupId: String) {
        throw GroupException.Unsupported()
    }

    private suspend fun <T> call(op: GroupOp, block: suspend () -> T): T = try {
        apiCall(block)
    } catch (e: ApiException) {
        throw e.toGroupException(op)
    }
}
