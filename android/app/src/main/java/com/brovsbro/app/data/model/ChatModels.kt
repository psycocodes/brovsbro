package com.brovsbro.app.data.model

/**
 * Chat models. They follow `backend/api/openapi.yaml` (`ChatMessage`, `ChatPage`, `ChatScope`,
 * `GET/POST /chat/{gameId}/{scope}`) except where noted: timestamps are epoch millis (the HTTP
 * layer parses the ISO `createdAt`).
 */

/** Wire values are lowercase (`group` / `global`). */
enum class ChatScope(val apiValue: String) {
    GROUP("group"),
    GLOBAL("global"),
}

/**
 * A room is one game x scope x group (the backend also keys it by day; the repository handles
 * the rollover). [groupId] is non-null exactly when [scope] is [ChatScope.GROUP].
 */
data class ChatRoom(val gameId: String, val scope: ChatScope, val groupId: String?)

data class ChatMessage(
    /** Opaque, strictly increasing per server; a string to avoid 53-bit integer loss. */
    val id: String,
    val gameId: String,
    val scope: ChatScope,
    /** Null for [ChatScope.GLOBAL]. */
    val groupId: String?,
    val userId: String,
    val displayName: String,
    val text: String,
    val createdAtMillis: Long,
)

/**
 * `ChatPage`: [messages] are **newest first** (as on the wire). [nextBefore] is the opaque cursor
 * to pass as `before` for the next older page; null when there is nothing older.
 */
data class ChatPage(
    val messages: List<ChatMessage>,
    val nextBefore: String?,
)

/**
 * Client-side cap on a message. The contract allows 1000 characters; the UI is stricter on purpose
 * (chat, not essays). Not a scoring rule, so it is fine to live in the client.
 */
const val MAX_CHAT_LENGTH = 500

/** Typed chat failures; real API repos map HTTP error codes onto these. */
sealed class ChatException(message: String) : Exception(message) {
    /** 403 `CHAT_LOCKED`: the player has no accepted result for this game today. */
    class Locked : ChatException("Finish today's game to unlock chat")

    /** 403 `FORBIDDEN`: not a member of the requested group. */
    class NotMember : ChatException("You are not in this group")

    /** 404 `NOT_FOUND`. */
    class NotFound : ChatException("Chat room not found")

    /** 429 `RATE_LIMITED`. */
    class RateLimited(val retryAfterSeconds: Int? = null) : ChatException("Slow down")

    /** 400 `VALIDATION_ERROR` (blank or too long). */
    class InvalidMessage : ChatException("Invalid message")

    class Network : ChatException("Network error")
}
