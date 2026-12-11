package com.brovsbro.app.feature.groups

import com.brovsbro.app.data.model.GroupException
import kotlinx.coroutines.CancellationException

/** UI-facing failure kinds for the group screens. */
enum class GroupError { INVALID_NAME, NO_GAMES, INVALID_CODE, NOT_CREATOR, CREATOR_CANNOT_LEAVE, NOT_FOUND, NETWORK, UNKNOWN }

fun Throwable.toGroupError(): GroupError = when (this) {
    is GroupException.InvalidName -> GroupError.INVALID_NAME
    is GroupException.NoGames -> GroupError.NO_GAMES
    is GroupException.InvalidInviteCode -> GroupError.INVALID_CODE
    is GroupException.NotCreator -> GroupError.NOT_CREATOR
    is GroupException.CreatorCannotLeave -> GroupError.CREATOR_CANNOT_LEAVE
    is GroupException.NotFound -> GroupError.NOT_FOUND
    is GroupException.Network -> GroupError.NETWORK
    else -> GroupError.UNKNOWN
}

fun GroupError.message(): String = when (this) {
    GroupError.INVALID_NAME -> "Enter a group name"
    GroupError.NO_GAMES -> "Pick at least one game"
    GroupError.INVALID_CODE -> "That invite code doesn't match any group"
    GroupError.NOT_CREATOR -> "Only the group creator can do that"
    GroupError.CREATOR_CANNOT_LEAVE -> "The creator can't leave the group"
    GroupError.NOT_FOUND -> "This group no longer exists"
    GroupError.NETWORK -> "Network problem. Check your connection and try again"
    GroupError.UNKNOWN -> "Something went wrong. Try again"
}

/** Runs [block], returning failures as a [Result] but never swallowing coroutine cancellation. */
internal suspend fun <T> groupCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
