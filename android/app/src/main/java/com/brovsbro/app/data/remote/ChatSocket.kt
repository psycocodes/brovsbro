package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatRoom
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** What a room subscriber hears from the socket. */
sealed interface RoomEvent {
    /** The server confirmed the subscription (also after every reconnect): time to backfill over REST. */
    data object Subscribed : RoomEvent

    data class Message(val message: ChatMessage) : RoomEvent

    /** The server refused or dropped this subscription (`CHAT_LOCKED`, `FORBIDDEN`, `NOT_FOUND`, ...). */
    data class Failed(val code: String) : RoomEvent
}

/** Live chat source for [RemoteChatRepository]; [ChatSocket] in the app, a fake in tests. */
interface ChatFeed {
    /** Subscribes to a room for as long as the returned flow is collected. */
    fun events(room: ChatRoom): Flow<RoomEvent>

    /** Game ids from `chat_unlocked` frames (a result was accepted somewhere, e.g. on another device). */
    val unlocked: SharedFlow<String>
}

/**
 * One shared chat WebSocket (`GET /chat/ws`) for every room being watched.
 *
 * The connection exists only while at least one [events] flow is collected. It then connects, sends
 * the `auth` frame, and (re)subscribes every watched room on `ready`; a `ping` goes out every
 * [pingIntervalMillis]. After any drop it reconnects with [backoffMillis] (reset once a connection
 * got as far as `ready`). Close code 4401 (bad token) stops reconnecting and calls [onUnauthorized].
 * `chat_unlocked` frames are published on [unlocked].
 */
class ChatSocket(
    private val client: OkHttpClient,
    private val baseUrl: String,
    private val tokenProvider: () -> String?,
    private val onUnauthorized: (token: String) -> Unit,
    private val scope: CoroutineScope,
    private val pingIntervalMillis: Long = 25_000,
    private val backoffMillis: (attempt: Int) -> Long = { attempt -> minOf(30_000L, 1_000L shl minOf(attempt, 5)) },
) : ChatFeed {
    private val lock = Any()
    private val listeners = HashMap<ChatRoom, MutableSet<SendChannel<RoomEvent>>>()
    private val refs = HashMap<String, ChatRoom>()
    private val nextRef = AtomicInteger()
    private var loop: Job? = null

    @Volatile private var socket: WebSocket? = null
    @Volatile private var ready = false

    private val _unlocked = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** Game ids from `chat_unlocked` frames (a result was accepted somewhere, e.g. on another device). */
    override val unlocked: SharedFlow<String> = _unlocked.asSharedFlow()

    /** Subscribes to [room] for as long as the returned flow is collected. */
    override fun events(room: ChatRoom): Flow<RoomEvent> = callbackFlow {
        synchronized(lock) {
            listeners.getOrPut(room) { HashSet() }.add(channel)
            if (loop == null) loop = scope.launch { runLoop() }
        }
        // `ready` is set before the connection snapshots the listeners, so one of the two sends this.
        if (ready) sendSubscribe(room)
        awaitClose {
            val roomIsGone = synchronized(lock) {
                val set = listeners[room]
                set?.remove(channel)
                (set != null && set.isEmpty()).also { if (it) listeners.remove(room) }
            }
            // Tell the server before the connection (if this was the last room) is closed.
            if (roomIsGone && ready) {
                socket?.send(ApiJson.encodeToString<WsClientFrame>(WsUnsubscribe(room.gameId, room.scope.apiValue, room.groupId)))
            }
            synchronized(lock) {
                if (listeners.isEmpty()) {
                    loop?.cancel()
                    loop = null
                }
            }
        }
    }.buffer(Channel.UNLIMITED)

    private class Outcome(val reachedReady: Boolean, val unauthorized: Boolean)

    private suspend fun runLoop() {
        val self = currentCoroutineContext()[Job]
        try {
            var attempt = 0
            while (scope.isActive) {
                val token = tokenProvider() ?: break
                val outcome = connectOnce(token)
                if (outcome.unauthorized) {
                    // Report first, so whoever reacts to the event already sees the session as rejected.
                    onUnauthorized(token)
                    dispatchAll(RoomEvent.Failed(ErrorCodes.UNAUTHORIZED))
                    break
                }
                attempt = if (outcome.reachedReady) 0 else attempt + 1
                delay(backoffMillis(attempt))
            }
        } finally {
            // Let the next subscriber start a fresh loop.
            synchronized(lock) { if (loop === self) loop = null }
        }
    }

    private suspend fun connectOnce(token: String): Outcome = coroutineScope {
        val done = CompletableDeferred<Outcome>()
        ready = false
        val ws = client.newWebSocket(
            Request.Builder().url(baseUrl.trimEnd('/') + "/chat/ws").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(ApiJson.encodeToString<WsClientFrame>(WsAuth(token)))
                }

                override fun onMessage(webSocket: WebSocket, text: String) = handleFrame(text)

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(code, null)
                    done.complete(Outcome(ready, unauthorized = code == CLOSE_UNAUTHORIZED))
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    done.complete(Outcome(ready, unauthorized = code == CLOSE_UNAUTHORIZED))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    done.complete(Outcome(ready, unauthorized = false))
                }
            },
        )
        socket = ws
        val pinger = launch {
            while (true) {
                delay(pingIntervalMillis)
                if (ready) ws.send(ApiJson.encodeToString<WsClientFrame>(WsPing))
            }
        }
        try {
            done.await()
        } finally {
            pinger.cancel()
            ready = false
            socket = null
            synchronized(lock) { refs.clear() }
            ws.close(1000, null)
        }
    }

    private fun handleFrame(text: String) {
        val frame = try {
            ApiJson.decodeFromString<WsServerFrame>(text)
        } catch (_: Exception) {
            return // an unknown frame type must not kill the connection
        }
        when (frame) {
            is WsReady -> {
                ready = true
                val rooms = synchronized(lock) { listeners.keys.toList() }
                rooms.forEach(::sendSubscribe)
            }
            is WsSubscribed -> dispatch(roomOf(frame.gameId, frame.scope, frame.groupId), RoomEvent.Subscribed)
            is WsMessage -> {
                val msg = frame.message.toDomain()
                dispatch(ChatRoom(msg.gameId, msg.scope, msg.groupId), RoomEvent.Message(msg))
            }
            is WsChatUnlocked -> _unlocked.tryEmit(frame.gameId)
            is WsError -> {
                val room = frame.ref?.let { ref -> synchronized(lock) { refs[ref] } }
                if (room != null) dispatch(room, RoomEvent.Failed(frame.error.code))
            }
            is WsUnsubscribed, WsPong -> Unit
        }
    }

    private fun roomOf(gameId: String, scope: String, groupId: String?) =
        ChatRoom(gameId, chatScopeFromWire(scope), groupId)

    private fun dispatch(room: ChatRoom, event: RoomEvent) {
        val targets = synchronized(lock) { listeners[room]?.toList().orEmpty() }
        targets.forEach { it.trySend(event) }
    }

    private fun dispatchAll(event: RoomEvent) {
        val targets = synchronized(lock) { listeners.values.flatten() }
        targets.forEach { it.trySend(event) }
    }

    private fun sendSubscribe(room: ChatRoom) {
        val ref = nextRef.incrementAndGet().toString()
        synchronized(lock) { refs[ref] = room }
        socket?.send(
            ApiJson.encodeToString<WsClientFrame>(WsSubscribe(ref, room.gameId, room.scope.apiValue, room.groupId)),
        )
    }

    private companion object {
        /** Server close code for a rejected token. */
        const val CLOSE_UNAUTHORIZED = 4401
    }
}
