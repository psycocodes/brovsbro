package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.GameException
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.ResultException

/**
 * [ApiException] to the typed exceptions the UI already understands. Anything unexpected (5xx, an
 * unknown code) becomes the `Network` variant: "try again" is the honest advice.
 */

/** What the failing auth call was doing; some codes mean different things per call. */
enum class AuthOp { START, VERIFY, GOOGLE, ME, UPDATE_NAME }

fun ApiException.toAuthException(op: AuthOp): AuthException = when (this) {
    is ApiException.Io -> AuthException.Network()
    is ApiException.Http -> when {
        code == ErrorCodes.RATE_LIMITED || status == 429 -> AuthException.RateLimited(retryAfterSeconds)
        code == ErrorCodes.INVALID_CODE -> AuthException.InvalidCode()
        code == ErrorCodes.INVALID_GOOGLE_TOKEN -> AuthException.InvalidGoogleToken()
        code == ErrorCodes.GOOGLE_NOT_CONFIGURED -> AuthException.GoogleNotConfigured()
        code == ErrorCodes.UNAUTHORIZED -> AuthException.NotSignedIn()
        code == ErrorCodes.VALIDATION_ERROR -> when (op) {
            AuthOp.START -> AuthException.InvalidEmail()
            AuthOp.VERIFY -> AuthException.InvalidCode()
            AuthOp.GOOGLE -> AuthException.InvalidGoogleToken()
            AuthOp.UPDATE_NAME -> AuthException.InvalidDisplayName()
            AuthOp.ME -> AuthException.Network()
        }
        else -> AuthException.Network()
    }
}

/** What the failing group call was doing; 404 means "bad invite code" only for join. */
enum class GroupOp { LIST, CREATE, JOIN, DETAIL, UPDATE, TODAY, LEAVE }

fun ApiException.toGroupException(op: GroupOp): GroupException = when (this) {
    is ApiException.Io -> GroupException.Network()
    is ApiException.Http -> when {
        status == 404 && op == GroupOp.JOIN -> GroupException.InvalidInviteCode()
        // Leave: 404 = no such group or not a member.
        status == 404 -> GroupException.NotFound()
        status == 403 -> GroupException.NotCreator()
        status == 400 -> when (op) {
            GroupOp.JOIN -> GroupException.InvalidInviteCode()
            GroupOp.CREATE, GroupOp.UPDATE -> GroupException.InvalidName()
            else -> GroupException.NotFound()
        }
        else -> GroupException.Network()
    }
}

/** Shared by the REST calls and the WebSocket `error` frames (which have a code but no status). */
fun chatExceptionFor(status: Int?, code: String?, retryAfterSeconds: Int? = null): ChatException = when {
    code == ErrorCodes.CHAT_LOCKED -> ChatException.Locked()
    code == ErrorCodes.FORBIDDEN || status == 403 -> ChatException.NotMember()
    code == ErrorCodes.NOT_FOUND || status == 404 -> ChatException.NotFound()
    code == ErrorCodes.RATE_LIMITED || status == 429 -> ChatException.RateLimited(retryAfterSeconds)
    code == ErrorCodes.VALIDATION_ERROR || status == 400 -> ChatException.InvalidMessage()
    else -> ChatException.Network()
}

fun ApiException.toChatException(): ChatException = when (this) {
    is ApiException.Io -> ChatException.Network()
    is ApiException.Http -> chatExceptionFor(status, code, retryAfterSeconds)
}

fun ApiException.toLeaderboardException(): LeaderboardException = when {
    this is ApiException.Http && status == 404 -> LeaderboardException.NotFound()
    else -> LeaderboardException.Network()
}

fun ApiException.toResultException(): ResultException = when (this) {
    is ApiException.Io -> ResultException.Network()
    is ApiException.Http -> when {
        status == 401 -> ResultException.NotSignedIn()
        status == 400 -> ResultException.Invalid()
        else -> ResultException.Network()
    }
}

fun ApiException.toGameException(): GameException = GameException()
