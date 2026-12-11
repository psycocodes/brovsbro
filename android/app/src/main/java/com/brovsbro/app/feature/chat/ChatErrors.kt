package com.brovsbro.app.feature.chat

import com.brovsbro.app.data.model.ChatException
import kotlinx.coroutines.CancellationException

/** UI-facing failure kinds for the chat screen. */
enum class ChatError { LOCKED, NOT_MEMBER, NOT_FOUND, RATE_LIMITED, INVALID_MESSAGE, NETWORK, UNKNOWN }

fun Throwable.toChatError(): ChatError = when (this) {
    is ChatException.Locked -> ChatError.LOCKED
    is ChatException.NotMember -> ChatError.NOT_MEMBER
    is ChatException.NotFound -> ChatError.NOT_FOUND
    is ChatException.RateLimited -> ChatError.RATE_LIMITED
    is ChatException.InvalidMessage -> ChatError.INVALID_MESSAGE
    is ChatException.Network -> ChatError.NETWORK
    else -> ChatError.UNKNOWN
}

fun ChatError.message(): String = when (this) {
    ChatError.LOCKED -> "Chat is locked until you finish today's game"
    ChatError.NOT_MEMBER -> "You're not in this group"
    ChatError.NOT_FOUND -> "This chat room doesn't exist"
    ChatError.RATE_LIMITED -> "You're sending messages too fast. Try again in a moment"
    ChatError.INVALID_MESSAGE -> "That message can't be sent"
    ChatError.NETWORK -> "Network problem. Check your connection and try again"
    ChatError.UNKNOWN -> "Something went wrong. Try again"
}

/** Runs [block], returning failures as a [Result] but never swallowing coroutine cancellation. */
internal suspend fun <T> chatCall(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}
