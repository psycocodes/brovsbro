package com.brovsbro.app.data.repository

import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatPage
import com.brovsbro.app.data.model.ChatScope
import kotlinx.coroutines.flow.Flow

/**
 * Post-game chat. Rooms are per game and scope; `groupId` is required for [ChatScope.GROUP] and
 * must be null for [ChatScope.GLOBAL]. Every call fails with [com.brovsbro.app.data.model.ChatException.Locked]
 * until the caller has an accepted result for the game today.
 *
 * Real implementation: [messages] = first `GET /chat/{gameId}/{scope}` page + `message` frames from
 * the WebSocket (backfill over REST after a reconnect); [loadOlder] = the same GET with `before`;
 * [send] = `POST /chat/{gameId}/{scope}`.
 */
interface ChatRepository {
    /**
     * Live message window, **oldest first** (newest at the end), re-emitted in full on every change.
     * Starts with the newest page and appends incoming messages. Fails (throws on collection) with
     * `ChatException.Locked` / `NotMember` / `Network`; collecting is what opens the live feed.
     */
    fun messages(gameId: String, scope: ChatScope, groupId: String?): Flow<List<ChatMessage>>

    /**
     * Messages older than what [messages] has emitted. [before] is the `nextBefore` of the previous
     * page; pass null for the first call and the repository continues from the oldest message it
     * emitted (it remembers that page's `nextBefore` per room). The page is newest first.
     */
    suspend fun loadOlder(gameId: String, scope: ChatScope, groupId: String?, before: String?): ChatPage

    /** Posts [text] (the backend trims it). Returns the stored message, which also shows up in [messages]. */
    suspend fun send(gameId: String, scope: ChatScope, groupId: String?, text: String): ChatMessage
}
