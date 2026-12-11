package com.brovsbro.app.data.model

/**
 * Group/clan models. They mirror the expected backend contract (docs/handouts/backend.md):
 * `GET /groups/{id}`, `GET /groups/{id}/today`, `PATCH /groups/{id}`.
 * [GroupSummary] (the list row) stays in Models.kt.
 */

data class GroupMember(
    val userId: String,
    val displayName: String,
    /** Games of the group this member has finished today; null when the backend does not report it (the contract has no such field yet). */
    val doneToday: Int?,
    val isCreator: Boolean,
    val isMe: Boolean,
)

data class GroupDetail(
    val id: String,
    val name: String,
    val members: List<GroupMember>,
    val inviteCode: String,
    val gameIds: List<String>,
    /** Opted in to appear on the global board as a clan. */
    val isClan: Boolean,
    val createdByMe: Boolean,
) {
    fun toSummary() = GroupSummary(id, name, members.size, gameIds, isClan)
}

/**
 * One row of `GET /groups/{id}/today`. The backend decides what a "group bonus" is;
 * the client only displays [membersDone]/[membersTotal].
 */
data class GroupTodayProgress(
    val gameId: String,
    /** Whether the current user has finished this game today. */
    val done: Boolean,
    val membersDone: Int,
    val membersTotal: Int,
    /** The backend's group-bonus rule is met for this game right now; the client only displays it. */
    val bonusActive: Boolean = false,
)

/** Typed failures for group calls; real API repos map HTTP errors onto these. */
sealed class GroupException(message: String) : Exception(message) {
    class InvalidName : GroupException("Group name is required")
    class NoGames : GroupException("Pick at least one game")
    class InvalidInviteCode : GroupException("Unknown invite code")
    class NotCreator : GroupException("Only the group creator can do that")
    class CreatorCannotLeave : GroupException("The creator cannot leave the group")
    class NotFound : GroupException("Group not found")
    /** The contract has no endpoint for this yet (leaving a group). */
    class Unsupported : GroupException("Not available yet")

    class Network : GroupException("Network error")
}

const val MAX_GROUP_NAME_LENGTH = 40
const val MAX_INVITE_CODE_LENGTH = 12

/** Invite codes are typed by hand: ignore case, spaces and dashes. */
fun normalizeInviteCode(raw: String): String =
    raw.filter { it.isLetterOrDigit() }.uppercase().take(MAX_INVITE_CODE_LENGTH)

/** The text we put in the share sheet; the link form comes with the backend's `/join/:code` page. */
fun inviteShareText(inviteCode: String) = "Join my Bro vs Bro group: $inviteCode"
