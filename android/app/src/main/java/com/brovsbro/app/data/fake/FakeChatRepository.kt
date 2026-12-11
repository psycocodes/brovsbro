package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatPage
import com.brovsbro.app.data.model.ChatRoom
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.ResultRepository
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * In-memory chat for running the UI without a backend.
 *
 * - Every room is seeded lazily with a few messages from made-up players.
 * - Like the backend, it is locked until the game is in [results]`.completedToday`
 *   ([ChatException.Locked]); group rooms also need membership via [groups] ([ChatException.NotMember]).
 * - While [messages] is collected, a canned message arrives every [incomingEveryMillis]
 *   (0 disables it; tests use [receive] instead).
 * - [pageSize] is the size of the live window and of each [loadOlder] page.
 */
class FakeChatRepository(
    private val results: ResultRepository,
    private val auth: AuthRepository,
    private val groups: GroupRepository? = null,
    private val incomingEveryMillis: Long = 20_000,
    private val latencyMillis: Long = 150,
    private val pageSize: Int = 8,
    private val clock: () -> Long = System::currentTimeMillis,
) : ChatRepository {

    private class Room(initial: List<ChatMessage>, pageSize: Int) {
        val all = MutableStateFlow(initial)

        /** Numeric id of the oldest message in the live window; also the first `loadOlder` cursor. */
        val windowStart: Long = initial.getOrNull(initial.size - pageSize)?.id?.toLong()
            ?: initial.firstOrNull()?.id?.toLong() ?: 0L
        var incomingCount = 0
    }

    private val rooms = HashMap<ChatRoom, Room>()
    private val nextId = AtomicLong(1)

    override fun messages(gameId: String, scope: ChatScope, groupId: String?): Flow<List<ChatMessage>> = flow {
        val key = ChatRoom(gameId, scope, groupId)
        checkAccess(key)
        val room = room(key)
        coroutineScope {
            if (incomingEveryMillis > 0) {
                launch {
                    while (true) {
                        delay(incomingEveryMillis)
                        val line = INCOMING[room.incomingCount++ % INCOMING.size]
                        receive(gameId, scope, groupId, line.first, line.second)
                    }
                }
            }
            emitAll(room.all.map { all -> all.filter { it.id.toLong() >= room.windowStart } })
        }
    }

    override suspend fun loadOlder(gameId: String, scope: ChatScope, groupId: String?, before: String?): ChatPage {
        val key = ChatRoom(gameId, scope, groupId)
        checkAccess(key)
        delayLatency()
        val room = room(key)
        val cursor = before?.toLongOrNull() ?: room.windowStart
        val older = room.all.value.filter { it.id.toLong() < cursor }
        val page = older.takeLast(pageSize)
        val hasMore = older.size > page.size
        return ChatPage(messages = page.reversed(), nextBefore = if (hasMore) page.first().id else null)
    }

    override suspend fun send(gameId: String, scope: ChatScope, groupId: String?, text: String): ChatMessage {
        val key = ChatRoom(gameId, scope, groupId)
        checkAccess(key)
        delayLatency()
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > CONTRACT_MAX_LENGTH) throw ChatException.InvalidMessage()
        val room = room(key) // seed first so ids stay increasing
        val me = auth.session.value?.user
        val message = ChatMessage(
            id = nextId.getAndIncrement().toString(),
            gameId = gameId,
            scope = scope,
            groupId = groupId,
            userId = me?.id ?: "me",
            displayName = me?.displayName ?: "You",
            text = trimmed,
            createdAtMillis = clock(),
        )
        append(room, message)
        return message
    }

    /** Simulates someone else posting into a room (the timer uses this; tests call it directly). */
    fun receive(gameId: String, scope: ChatScope, groupId: String?, displayName: String, text: String): ChatMessage {
        val room = room(ChatRoom(gameId, scope, groupId)) // seed first so ids stay increasing
        val message = ChatMessage(
            id = nextId.getAndIncrement().toString(),
            gameId = gameId,
            scope = scope,
            groupId = groupId,
            userId = "fake-$displayName",
            displayName = displayName,
            text = text,
            createdAtMillis = clock(),
        )
        append(room, message)
        return message
    }

    private fun append(room: Room, message: ChatMessage) {
        room.all.value = room.all.value + message
    }

    private suspend fun delayLatency() {
        if (latencyMillis > 0) delay(latencyMillis)
    }

    private suspend fun checkAccess(key: ChatRoom) {
        if (key.gameId !in results.completedToday.value) throw ChatException.Locked()
        if (key.scope == ChatScope.GROUP) {
            val groupId = key.groupId ?: throw ChatException.NotFound()
            if (groups != null && groups.myGroups().none { it.id == groupId }) throw ChatException.NotMember()
        }
    }

    private fun room(key: ChatRoom): Room = synchronized(rooms) {
        rooms.getOrPut(key) {
            val now = clock()
            val messages = SEED.mapIndexed { index, (name, text) ->
                ChatMessage(
                    id = nextId.getAndIncrement().toString(),
                    gameId = key.gameId,
                    scope = key.scope,
                    groupId = key.groupId,
                    userId = "fake-$name",
                    displayName = name,
                    text = text,
                    createdAtMillis = now - (SEED.size - index) * 4 * 60_000L,
                )
            }
            Room(messages, pageSize)
        }
    }

    private companion object {
        /** The OpenAPI limit; the UI enforces a stricter one. */
        const val CONTRACT_MAX_LENGTH = 1000

        val SEED = listOf(
            "kai" to "that one was brutal",
            "aarav" to "got it in 3, no spoilers yet lol",
            "riya" to "is it just me or was today harder than yesterday",
            "mohikshit" to "second guess cost me",
            "kai" to "classic",
            "letsbecool" to "streak saved at the last minute",
            "aarav" to "who else is done?",
            "riya" to "me! finished before lunch",
            "mohikshit" to "gg",
            "kai" to "tomorrow we go again",
            "letsbecool" to "same time?",
            "riya" to "always",
        )

        val INCOMING = listOf(
            "kai" to "just finished, that was close",
            "aarav" to "anyone else get stuck at the end?",
            "riya" to "ok that was fun",
            "mohikshit" to "streak lives another day",
        )
    }
}
