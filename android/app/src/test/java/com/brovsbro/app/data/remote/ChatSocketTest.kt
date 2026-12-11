package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.ChatRoom
import com.brovsbro.app.data.model.ChatScope
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs [ChatSocket] against MockWebServer's WebSocket support: auth, subscribe, messages, reconnect, ping. */
class ChatSocketTest {
    /** The server side of one connection: records client frames and answers like the backend. */
    private class ServerSide(private val onFrame: (WebSocket, String) -> Unit) : WebSocketListener() {
        val frames = LinkedBlockingQueue<String>()
        val seen = CopyOnWriteArrayList<String>()

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(code, null)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            frames.add(text)
            seen.add(text)
            onFrame(webSocket, text)
        }

        fun next(): String = frames.poll(5, TimeUnit.SECONDS) ?: error("no frame from the client")
    }

    private val server = MockWebServer().apply { start() }
    private val client = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val rejected = CopyOnWriteArrayList<String>()
    private val global = ChatRoom("wordle", ChatScope.GLOBAL, null)

    @After
    fun tearDown() {
        scope.cancel()
        client.dispatcher.executorService.shutdown()
        server.close()
    }

    private fun socket(ping: Long = 60_000) = ChatSocket(
        client = client,
        baseUrl = server.url("/").toString(),
        tokenProvider = { "tok" },
        onUnauthorized = { rejected += it },
        scope = scope,
        pingIntervalMillis = ping,
        backoffMillis = { 50 },
    )

    private fun enqueue(side: WebSocketListener) =
        server.enqueue(MockResponse.Builder().webSocketUpgrade(side).build())

    private fun message(id: Int) =
        """{"type":"message","message":${Fixtures.chatMessage(id)}}"""

    /**
     * A well-behaved backend: `ready` after `auth`, `subscribed` (then, if asked, a message) after
     * `subscribe`, `pong` after `ping`.
     */
    private fun backend(pushOnSubscribe: List<String> = emptyList(), after: (WebSocket, String) -> Unit = { _, _ -> }) =
        ServerSide { ws, text ->
            when {
                """"type":"auth"""" in text -> ws.send("""{"type":"ready","userId":"${Fixtures.USER_ID}"}""")
                """"type":"subscribe"""" in text -> {
                    val ref = Regex(""""ref":"([^"]+)"""").find(text)?.groupValues?.get(1)
                    val game = Regex(""""gameId":"([^"]+)"""").find(text)?.groupValues?.get(1)
                    ws.send("""{"type":"subscribed","ref":"$ref","gameId":"$game","scope":"global","groupId":null}""")
                    pushOnSubscribe.forEach { ws.send(it) }
                }
                """"type":"ping"""" in text -> ws.send("""{"type":"pong"}""")
            }
            after(ws, text)
        }

    @Test
    fun `auth first, then subscribe, then live messages`() = runBlocking {
        val side = backend(pushOnSubscribe = listOf(message(101)))
        enqueue(side)

        val events = withTimeout(10_000) { socket().events(global).take(2).toList() }

        assertEquals(RoomEvent.Subscribed, events[0])
        assertEquals("101", (events[1] as RoomEvent.Message).message.id)
        assertEquals("""{"type":"auth","token":"tok"}""", side.next())
        val subscribe = side.next()
        assertTrue(subscribe, subscribe.startsWith("""{"type":"subscribe","ref":"""))
        assertTrue(subscribe, """"gameId":"wordle","scope":"global"""" in subscribe)
    }

    @Test
    fun `several rooms share one connection`() = runBlocking {
        val side = backend()
        enqueue(side)
        val socket = socket()
        val other = ChatRoom("globle", ChatScope.GLOBAL, null)

        val a = scope.async { withTimeout(10_000) { socket.events(global).first() } }
        val b = scope.async { withTimeout(10_000) { socket.events(other).first() } }
        assertEquals(RoomEvent.Subscribed, a.await())
        assertEquals(RoomEvent.Subscribed, b.await())

        assertEquals(1, server.requestCount)
        assertEquals(1, side.seen.count { """"type":"auth"""" in it })
        assertEquals(2, side.seen.count { """"type":"subscribe"""" in it })
    }

    @Test
    fun `a refused subscription surfaces as Failed with the error code`() = runBlocking {
        enqueue(
            ServerSide { ws, text ->
                if ("\"type\":\"auth\"" in text) ws.send("""{"type":"ready","userId":"u"}""")
                if ("\"type\":\"subscribe\"" in text) {
                    val ref = Regex(""""ref":"([^"]+)"""").find(text)!!.groupValues[1]
                    ws.send("""{"type":"error","ref":"$ref","error":{"code":"CHAT_LOCKED","message":"locked"}}""")
                }
            },
        )
        val event = withTimeout(10_000) { socket().events(global).first() }
        assertEquals(RoomEvent.Failed("CHAT_LOCKED"), event)
    }

    @Test
    fun `it reconnects after a drop and subscribes again`() = runBlocking {
        enqueue(backend(after = { ws, text -> if ("\"type\":\"subscribe\"" in text) ws.close(1001, "going away") }))
        val second = backend(pushOnSubscribe = listOf(message(7)))
        enqueue(second)

        val events = withTimeout(10_000) { socket().events(global).take(3).toList() }

        // Subscribed (1st connection), then Subscribed + Message after the reconnect.
        assertEquals(RoomEvent.Subscribed, events[0])
        assertEquals(RoomEvent.Subscribed, events[1])
        assertEquals("7", (events[2] as RoomEvent.Message).message.id)
        assertEquals(2, server.requestCount)
        assertEquals("""{"type":"auth","token":"tok"}""", second.next())
    }

    @Test
    fun `it keeps retrying while the server is down`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(503).build())
        enqueue(backend())
        val event = withTimeout(10_000) { socket().events(global).first() }
        assertEquals(RoomEvent.Subscribed, event)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `it pings on the interval`() = runBlocking {
        val side = backend()
        enqueue(side)
        val job = scope.launch { socket(ping = 80).events(global).collect { } }
        try {
            withTimeout(10_000) { while (side.seen.count { """"type":"ping"""" in it } < 2) delay(20) }
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `chat_unlocked frames are published`() = runBlocking {
        enqueue(backend(pushOnSubscribe = listOf("""{"type":"chat_unlocked","gameId":"globle"}""")))
        val socket = socket()
        // UNDISPATCHED: the collector is subscribed before the connection can deliver the frame.
        val unlocked = scope.async(start = CoroutineStart.UNDISPATCHED) { socket.unlocked.first() }
        val job = scope.launch { socket.events(global).collect { } }
        try {
            assertEquals("globle", withTimeout(10_000) { unlocked.await() })
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `leaving the room unsubscribes`() = runBlocking {
        val side = backend()
        enqueue(side)
        val job = scope.launch { socket().events(global).collect { } }
        withTimeout(10_000) { while (side.seen.none { """"type":"subscribe"""" in it }) delay(10) }
        // Wait for `subscribed` to have been processed (ready is then certainly set).
        delay(200)
        job.cancel()
        withTimeout(10_000) { while (side.seen.none { """"type":"unsubscribe"""" in it }) delay(10) }
    }

    @Test
    fun `a rejected token stops reconnecting and is reported`() = runBlocking {
        enqueue(
            ServerSide { ws, text ->
                if ("\"type\":\"auth\"" in text) {
                    ws.send("""{"type":"error","error":{"code":"UNAUTHORIZED","message":"bad"}}""")
                    ws.close(4401, "unauthorized")
                }
            },
        )
        val event = withTimeout(10_000) { socket().events(global).first() }
        assertEquals(RoomEvent.Failed("UNAUTHORIZED"), event)
        assertEquals(listOf("tok"), rejected.toList())
        delay(300)
        assertEquals(1, server.requestCount)
    }
}
