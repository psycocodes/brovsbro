package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatPage
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.model.ClanLeaderboard
import com.brovsbro.app.data.model.ClanLeaderboardEntry
import com.brovsbro.app.data.model.CompletionSignal
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupMember
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.GroupTodayProgress
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.model.PlayerLeaderboardEntry
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import java.time.OffsetDateTime
import kotlinx.serialization.json.Json

/** The one [Json] configuration for REST bodies and WebSocket frames. */
val ApiJson: Json = Json {
    // New server fields must not break old clients.
    ignoreUnknownKeys = true
    // Null optional request fields are omitted rather than sent as `null`.
    explicitNulls = false
}

/** RFC 3339 (`2026-12-11T10:15:30.123Z`, offsets allowed) to epoch millis. */
fun parseIsoMillis(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

// ---- Auth / me ----------------------------------------------------------------------------

fun UserDto.toDomain() = User(
    id = id,
    email = email,
    displayName = displayName,
    streakDays = streakDays,
    totalPoints = totalPoints,
)

fun AuthSessionDto.toDomain() = Session(token = token, user = user.toDomain())

// ---- Games --------------------------------------------------------------------------------

fun GameDto.toDomain() = Game(
    id = id,
    name = name,
    url = url,
    requiresAccount = requiresAccount,
    // An unknown signal is treated as the weakest one.
    completion = CompletionSignal.entries.firstOrNull { it.name == completion } ?: CompletionSignal.MANUAL,
)

// ---- Groups -------------------------------------------------------------------------------

fun GroupSummaryDto.toDomain() = GroupSummary(id, name, memberCount, gameIds, isClan)

/** [myUserId] decides `isMe` and `createdByMe`; null (signed out) marks nobody. */
fun GroupDto.toDomain(myUserId: String?) = GroupDetail(
    id = id,
    name = name,
    members = members.map {
        GroupMember(
            userId = it.userId,
            displayName = it.displayName,
            // The contract has no per-member progress; the UI hides it for null.
            doneToday = null,
            isCreator = it.isCreator,
            isMe = it.userId == myUserId,
        )
    },
    inviteCode = inviteCode,
    gameIds = gameIds,
    isClan = isClan,
    createdByMe = myUserId != null && createdBy == myUserId,
)

fun GroupTodayEntryDto.toDomain() = GroupTodayProgress(
    gameId = gameId,
    done = done,
    membersDone = membersDone,
    membersTotal = membersTotal,
    bonusActive = bonusActive,
)

// ---- Results ------------------------------------------------------------------------------

fun CapturedResult.toRequest(timezone: String?) = SubmitResultRequest(
    gameId = gameId,
    text = text,
    source = source.name,
    capturedAt = capturedAtMillis,
    timezone = timezone,
)

// ---- Leaderboards -------------------------------------------------------------------------

/** Unknown periods fall back to the requested one (the server echoes it). */
private fun periodOf(wire: String, fallback: Period) = Period.entries.firstOrNull { it.apiValue == wire } ?: fallback

fun PlayerLeaderboardEntryDto.toDomain() = PlayerLeaderboardEntry(rank, userId, displayName, points, streakDays)

fun PlayerLeaderboardDto.toDomain(requested: Period) = PlayerLeaderboard(
    period = periodOf(period, requested),
    entries = entries.map { it.toDomain() },
    me = me?.toDomain(),
)

fun ClanLeaderboardEntryDto.toDomain() =
    ClanLeaderboardEntry(rank, groupId, name, memberCount, points, streakDays, isMine)

fun ClanLeaderboardDto.toDomain(requested: Period) = ClanLeaderboard(
    period = periodOf(period, requested),
    entries = entries.map { it.toDomain() },
    me = me?.toDomain(),
)

// ---- Chat ---------------------------------------------------------------------------------

fun chatScopeFromWire(value: String): ChatScope =
    ChatScope.entries.firstOrNull { it.apiValue == value } ?: ChatScope.GLOBAL

fun ChatMessageDto.toDomain() = ChatMessage(
    id = id,
    gameId = gameId,
    scope = chatScopeFromWire(scope),
    groupId = groupId,
    userId = userId,
    displayName = displayName,
    text = text,
    createdAtMillis = parseIsoMillis(createdAt),
)

fun ChatPageDto.toDomain() = ChatPage(messages = messages.map { it.toDomain() }, nextBefore = nextBefore)
