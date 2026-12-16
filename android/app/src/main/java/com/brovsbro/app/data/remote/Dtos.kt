package com.brovsbro.app.data.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * Wire DTOs, one per schema in `backend/api/openapi.yaml`. They stay close to the JSON (enums are
 * plain strings so a new server value cannot break parsing); [ApiMappers] turns them into the
 * domain models. Optional wire fields default to null.
 */

// ---- Errors -------------------------------------------------------------------------------

@Serializable
data class ErrorBody(val code: String, val message: String = "")

/** `{ "error": { "code", "message" } }` on every non-2xx response. */
@Serializable
data class ErrorResponse(val error: ErrorBody)

// ---- Auth / me ----------------------------------------------------------------------------

@Serializable
data class StartLoginRequest(val email: String)

@Serializable
data class VerifyLoginRequest(val email: String, val code: String)

@Serializable
data class GoogleLoginRequest(val idToken: String)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val displayName: String,
    val timezone: String? = null,
    val streakDays: Int,
    val totalPoints: Int,
)

@Serializable
data class AuthSessionDto(val token: String, val user: UserDto)

/** At least one field must be set; nulls are not sent. */
@Serializable
data class UpdateMeRequest(val displayName: String? = null, val timezone: String? = null)

// ---- Games --------------------------------------------------------------------------------

/** `type` is `LOCAL_MIDNIGHT` or `UTC_AT` (then [time] is `HH:MM`). The client does not use it yet. */
@Serializable
data class ResetRuleDto(val type: String, val time: String? = null)

@Serializable
data class GameDto(
    val id: String,
    val name: String,
    val url: String,
    val requiresAccount: Boolean,
    /** `SHARE_TEXT` or `MANUAL`. */
    val completion: String,
    val resetRule: ResetRuleDto? = null,
)

// ---- Groups -------------------------------------------------------------------------------

@Serializable
data class GroupSummaryDto(
    val id: String,
    val name: String,
    val memberCount: Int,
    val gameIds: List<String>,
    val isClan: Boolean,
)

@Serializable
data class GroupMemberDto(
    val userId: String,
    val displayName: String,
    val isCreator: Boolean,
    val joinedAt: String,
    /** How many of the group's games this member finished today. */
    val doneToday: Int,
)

/** `Group`: [GroupSummaryDto] plus the members-only fields. */
@Serializable
data class GroupDto(
    val id: String,
    val name: String,
    val memberCount: Int,
    val gameIds: List<String>,
    val isClan: Boolean,
    val inviteCode: String,
    val createdBy: String,
    val createdAt: String,
    val members: List<GroupMemberDto>,
)

@Serializable
data class CreateGroupRequest(val name: String, val gameIds: List<String>)

@Serializable
data class JoinGroupRequest(val inviteCode: String)

/** At least one field must be set; nulls are not sent. */
@Serializable
data class UpdateGroupRequest(
    val name: String? = null,
    val isClan: Boolean? = null,
    val gameIds: List<String>? = null,
)

@Serializable
data class GroupTodayEntryDto(
    val gameId: String,
    val done: Boolean,
    val membersDone: Int,
    val membersTotal: Int,
    val bonusActive: Boolean,
)

// ---- Results ------------------------------------------------------------------------------

/** [source] is the `CaptureSource` name (`WEB_SHARE`, `CLIPBOARD`, `MANUAL`, `PASTE`, `SHARE_INTENT`). */
@Serializable
data class SubmitResultRequest(
    val gameId: String,
    val text: String,
    val source: String,
    /** Device clock, epoch millis. */
    val capturedAt: Long,
    val timezone: String? = null,
)

@Serializable
data class ResultScoreDto(
    val points: Int,
    val summary: String,
    val detail: JsonObject? = null,
)

@Serializable
data class SubmitResultResponseDto(
    val accepted: Boolean,
    val duplicate: Boolean,
    val puzzleId: String? = null,
    val score: ResultScoreDto? = null,
    val chatUnlocked: Boolean,
    /** `UNPARSEABLE`, `WRONG_GAME` or `WRONG_PUZZLE`; null when nothing is wrong. */
    val reason: String? = null,
)

@Serializable
data class TodayResultDto(
    val gameId: String,
    val puzzleId: String,
    val score: ResultScoreDto? = null,
    val submittedAt: String,
)

// ---- Leaderboards -------------------------------------------------------------------------

@Serializable
data class PlayerLeaderboardEntryDto(
    val rank: Int,
    val userId: String,
    val displayName: String,
    val points: Int,
    val streakDays: Int,
)

@Serializable
data class PlayerLeaderboardDto(
    val period: String,
    val entries: List<PlayerLeaderboardEntryDto>,
    val me: PlayerLeaderboardEntryDto? = null,
)

@Serializable
data class ClanLeaderboardEntryDto(
    val rank: Int,
    val groupId: String,
    val name: String,
    val memberCount: Int,
    val points: Int,
    val streakDays: Int,
    val isMine: Boolean,
)

@Serializable
data class ClanLeaderboardDto(
    val period: String,
    val entries: List<ClanLeaderboardEntryDto>,
    val me: ClanLeaderboardEntryDto? = null,
)

// ---- Chat ---------------------------------------------------------------------------------

@Serializable
data class ChatMessageDto(
    val id: String,
    val gameId: String,
    /** `group` or `global`. */
    val scope: String,
    val groupId: String? = null,
    val userId: String,
    val displayName: String,
    val text: String,
    val createdAt: String,
)

@Serializable
data class ChatPageDto(
    /** Newest first. */
    val messages: List<ChatMessageDto>,
    val nextBefore: String? = null,
)

@Serializable
data class PostChatMessageRequest(val text: String)
