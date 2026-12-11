package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatPage
import com.brovsbro.app.data.model.ChatRoom
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.data.repository.ResultRepository
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch

/**
 * Chat over REST (history, sending) and the shared [ChatSocket] (live messages).
 *
 * - [messages]: the newest REST page, then socket messages and my own sends merged in, de-duplicated
 *   by id and kept oldest first. Every `subscribed` confirmation (so also after a reconnect) re-reads
 *   the newest page to fill any gap.
 * - The older-history cursor is remembered per room: opening a room stores the first page's
 *   `nextBefore`, which is what `loadOlder(before = null)` continues from.
 * - A `chat_unlocked` frame refreshes [results] so the UI unlocks without polling.
 */
class RemoteChatRepository(
    private val api: BroVsBroApi,
    private val socket: ChatSocket,
    results: ResultRepository,
    scope: CoroutineScope,
    private val pageSize: Int = 50,
) : ChatRepository {

    /** `nextBefore` of the oldest page fetched for a room; a stored null means "nothing older". */
    private class Cursor(val nextBefore: String?)

    private val cursors = ConcurrentHashMap<ChatRoom, Cursor>()

    /** Messages I posted, so they appear even while the socket is down. */
    private val sent = MutableSharedFlow<ChatMessage>(extraBufferCapacity = 16)

    init {
        scope.launch { socket.unlocked.collect { results.refresh() } }
    }

    override fun messages(gameId: String, scope: ChatScope, groupId: String?): Flow<List<ChatMessage>> = flow {
        val room = ChatRoom(gameId, scope, groupId)
        val first = fetchPage(room, before = null)
        cursors[room] = Cursor(first.nextBefore)
        val window = LinkedHashMap<String, ChatMessage>()
        first.messages.forEach { window[it.id] = it }
        emit(window.sortedSnapshot())

        val live = socket.events(room).transform { event ->
            when (event) {
                is RoomEvent.Message -> emit(listOf(event.message))
                // Fill what was missed while disconnected; a failure here is not worth ending the feed.
                RoomEvent.Subscribed -> emit(try { fetchPage(room, before = null).messages } catch (_: ChatException) { emptyList() })
                is RoomEvent.Failed -> throw chatExceptionFor(status = null, code = event.code)
            }
        }
        val mine = sent.filter { it.gameId == gameId && it.scope == scope && it.groupId == groupId }.map { listOf(it) }
        merge(live, mine).collect { batch ->
            var changed = false
            for (m in batch) if (window.put(m.id, m) == null) changed = true
            if (changed) emit(window.sortedSnapshot())
        }
    }

    override suspend fun loadOlder(gameId: String, scope: ChatScope, groupId: String?, before: String?): ChatPage {
        val room = ChatRoom(gameId, scope, groupId)
        val cursor = before ?: when (val known = cursors[room]) {
            null -> null // never opened: this is simply the newest page
            else -> known.nextBefore ?: return ChatPage(emptyList(), null)
        }
        val page = fetchPage(room, cursor)
        cursors[room] = Cursor(page.nextBefore)
        return page
    }

    override suspend fun send(gameId: String, scope: ChatScope, groupId: String?, text: String): ChatMessage {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ChatException.InvalidMessage()
        val message = try {
            apiCall { api.postChatMessage(gameId, scope.apiValue, groupId, PostChatMessageRequest(trimmed)) }.toDomain()
        } catch (e: ApiException) {
            throw e.toChatException()
        }
        sent.tryEmit(message)
        return message
    }

    private suspend fun fetchPage(room: ChatRoom, before: String?): ChatPage = try {
        apiCall {
            api.listChatMessages(room.gameId, room.scope.apiValue, room.groupId, before, pageSize)
        }.toDomain()
    } catch (e: ApiException) {
        throw e.toChatException()
    }

    /** Ids are opaque but strictly increasing numeric strings: shorter is older, then lexicographic. */
    private fun Map<String, ChatMessage>.sortedSnapshot(): List<ChatMessage> =
        values.sortedWith(compareBy<ChatMessage>({ it.id.length }, { it.id }))
}
