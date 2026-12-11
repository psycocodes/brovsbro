package com.brovsbro.app.data.remote

import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatRoom
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteChatRepositoryTest {
    /** Stand-in for the socket: tests push [RoomEvent]s and `chat_unlocked` ids by hand. */
    private class FakeFeed : ChatFeed {
        val events = MutableSharedFlow<RoomEvent>(extraBufferCapacity = 64)
        val unlockedIds = MutableSharedFlow<String>(extraBufferCapacity = 8)
        val rooms = mutableListOf<ChatRoom>()
        override fun events(room: ChatRoom): Flow<RoomEvent> = events.onSubscription { rooms += room }
        override val unlocked: SharedFlow<String> = unlockedIds.asSharedFlow()
    }

    private val rig = ApiTestRig()
    private val feed = FakeFeed()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
        rig.close()
    }

    private fun repo(results: ResultRepository = FakeResultRepository()) = RemoteChatRepository(rig.api, feed, results, scope)

    private fun msg(id: Int, text: String = "m$id") = ChatMessage(
        id = id.toString(), gameId = "wordle", scope = ChatScope.GLOBAL, groupId = null, userId = Fixtures.USER_ID,
        displayName = "aarav", text = text, createdAtMillis = 0,
    )

    /** Collects [flow] on [scope] and lets the test wait for the list of ids it last emitted. */
    private class Collector(flow: Flow<List<ChatMessage>>, scope: CoroutineScope) {
        @Volatile var latest: List<String> = emptyList()
        @Volatile var failure: Throwable? = null
        val job = scope.launch {
            try {
                flow.collect { latest = it.map { m -> m.id } }
            } catch (e: Throwable) {
                failure = e
            }
        }

        suspend fun awaitIds(vararg ids: String) = withTimeout(5_000) {
            while (latest != ids.toList()) kotlinx.coroutines.delay(10)
        }
    }

    private suspend fun awaitSubscribed() = withTimeout(5_000) { while (feed.rooms.isEmpty()) kotlinx.coroutines.delay(10) }

    @Test
    fun `history is read newest first from REST and emitted oldest first`() = runBlocking {
        rig.json(Fixtures.chatPage(listOf(12, 11, 10), nextBefore = "10"))
        val room = Collector(repo().messages("wordle", ChatScope.GLOBAL, null), scope)

        room.awaitIds("10", "11", "12")
        val get = rig.request()
        assertEquals("/chat/wordle/global", get.url.encodedPath)
        assertNull(get.url.queryParameter("groupId"))
        room.job.cancel()
    }

    @Test
    fun `group rooms send the group id`() = runBlocking {
        val g = Fixtures.GROUP_ID
        rig.json(Fixtures.chatPage(emptyList(), null))
        val room = Collector(repo().messages("wordle", ChatScope.GROUP, g), scope)
        room.awaitIds()
        assertEquals(g, rig.request().url.queryParameter("groupId"))
        room.job.cancel()
    }

    @Test
    fun `loadOlder(null) continues from the cursor the room remembered, page after page`() = runBlocking {
        val chat = repo()
        rig.json(Fixtures.chatPage(listOf(30, 29, 28), nextBefore = "28"))
        val room = Collector(chat.messages("wordle", ChatScope.GLOBAL, null), scope)
        room.awaitIds("28", "29", "30")
        rig.request()

        rig.json(Fixtures.chatPage(listOf(27, 26), nextBefore = "26"))
        val older = chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        assertEquals(listOf("27", "26"), older.messages.map { it.id })
        assertEquals("26", older.nextBefore)
        assertEquals("28", rig.request().url.queryParameter("before"))

        // The next call (still before = null) continues from the page just fetched.
        rig.json(Fixtures.chatPage(listOf(25), nextBefore = null))
        chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        assertEquals("26", rig.request().url.queryParameter("before"))

        // Nothing older: no request at all.
        val before = rig.server.requestCount
        val done = chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        assertTrue(done.messages.isEmpty())
        assertNull(done.nextBefore)
        assertEquals(before, rig.server.requestCount)
        room.job.cancel()
    }

    @Test
    fun `an explicit cursor wins and is remembered`() = runBlocking {
        val chat = repo()
        rig.json(Fixtures.chatPage(listOf(9), nextBefore = "9"))
        chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = "50")
        assertEquals("50", rig.request().url.queryParameter("before"))
        rig.json(Fixtures.chatPage(listOf(8), nextBefore = null))
        chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        assertEquals("9", rig.request().url.queryParameter("before"))
    }

    @Test
    fun `cursors are per room`() = runBlocking {
        val chat = repo()
        rig.json(Fixtures.chatPage(listOf(3), nextBefore = "3"))
        chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        rig.request()
        // A different game's room has no cursor yet: it loads its newest page, not "before 3".
        rig.json(Fixtures.chatPage(listOf(7), nextBefore = null))
        chat.loadOlder("globle", ChatScope.GLOBAL, null, before = null)
        val get = rig.request()
        assertEquals("/chat/globle/global", get.url.encodedPath)
        assertNull(get.url.queryParameter("before"))
    }

    @Test
    fun `reopening a room resets its cursor to the new first page`() = runBlocking {
        val chat = repo()
        rig.json(Fixtures.chatPage(listOf(30), nextBefore = "30"))
        val first = Collector(chat.messages("wordle", ChatScope.GLOBAL, null), scope)
        first.awaitIds("30")
        first.job.cancel()
        rig.request()

        rig.json(Fixtures.chatPage(listOf(40, 39), nextBefore = "39"))
        val second = Collector(chat.messages("wordle", ChatScope.GLOBAL, null), scope)
        second.awaitIds("39", "40")
        rig.request()

        rig.json(Fixtures.chatPage(listOf(38), nextBefore = null))
        chat.loadOlder("wordle", ChatScope.GLOBAL, null, before = null)
        assertEquals("39", rig.request().url.queryParameter("before"))
        second.job.cancel()
    }

    @Test
    fun `live messages merge in order and are de-duplicated by id`() = runBlocking {
        rig.json(Fixtures.chatPage(listOf(11, 10), nextBefore = "10"))
        val room = Collector(repo().messages("wordle", ChatScope.GLOBAL, null), scope)
        room.awaitIds("10", "11")
        awaitSubscribed()

        feed.events.emit(RoomEvent.Message(msg(12)))
        feed.events.emit(RoomEvent.Message(msg(11))) // already in the first page
        feed.events.emit(RoomEvent.Message(msg(13)))
        room.awaitIds("10", "11", "12", "13")
        room.job.cancel()
    }

    @Test
    fun `ids sort numerically, not as text`() = runBlocking {
        rig.json(Fixtures.chatPage(listOf(9), nextBefore = null))
        val room = Collector(repo().messages("wordle", ChatScope.GLOBAL, null), scope)
        room.awaitIds("9")
        awaitSubscribed()
        feed.events.emit(RoomEvent.Message(msg(10)))
        room.awaitIds("9", "10")
        room.job.cancel()
    }

    @Test
    fun `a subscription confirmation backfills what was missed`() = runBlocking {
        rig.json(Fixtures.chatPage(listOf(10), nextBefore = null))
        val room = Collector(repo().messages("wordle", ChatScope.GLOBAL, null), scope)
        room.awaitIds("10")
        awaitSubscribed()

        rig.json(Fixtures.chatPage(listOf(12, 11, 10), nextBefore = null))
        feed.events.emit(RoomEvent.Subscribed)
        room.awaitIds("10", "11", "12")
        room.job.cancel()
    }

    @Test
    fun `the room I send into shows my message even without the socket`() = runBlocking {
        val chat = repo()
        rig.json(Fixtures.chatPage(listOf(10), nextBefore = null))
        val room = Collector(chat.messages("wordle", ChatScope.GLOBAL, null), scope)
        room.awaitIds("10")
        awaitSubscribed()

        rig.json(Fixtures.chatMessage(11, "hi"), code = 201)
        val sent = chat.send("wordle", ChatScope.GLOBAL, null, "  hi  ")
        assertEquals("11", sent.id)
        room.awaitIds("10", "11")

        rig.request()
        val post = rig.request()
        assertEquals("POST", post.method)
        assertEquals("""{"text":"hi"}""", post.body!!.utf8())
        room.job.cancel()
    }

    @Test
    fun `locked and not-member errors surface from REST and from the socket`() = runBlocking {
        rig.apiError(403, "CHAT_LOCKED")
        expectThrows<ChatException.Locked> { repo().messages("wordle", ChatScope.GLOBAL, null).first() }

        rig.json(Fixtures.chatPage(emptyList(), null))
        val room = Collector(repo().messages("wordle", ChatScope.GROUP, Fixtures.GROUP_ID), scope)
        room.awaitIds()
        awaitSubscribed()
        feed.events.emit(RoomEvent.Failed("FORBIDDEN"))
        withTimeout(5_000) { while (room.failure == null) kotlinx.coroutines.delay(10) }
        assertTrue(room.failure is ChatException.NotMember)
    }

    @Test
    fun `send errors are typed`() = runBlocking {
        val chat = repo()
        rig.apiError(429, "RATE_LIMITED", "slow", "Retry-After" to "3")
        val limited = expectThrows<ChatException.RateLimited> { chat.send("wordle", ChatScope.GLOBAL, null, "hi") }
        assertEquals(3, limited.retryAfterSeconds)
        rig.apiError(403, "CHAT_LOCKED")
        expectThrows<ChatException.Locked> { chat.send("wordle", ChatScope.GLOBAL, null, "hi") }
        expectThrows<ChatException.InvalidMessage> { chat.send("wordle", ChatScope.GLOBAL, null, "   ") }
        rig.server.close()
        expectThrows<ChatException.Network> { chat.send("wordle", ChatScope.GLOBAL, null, "hi") }
        Unit
    }

    @Test
    fun `a chat_unlocked frame refreshes the results`() = runBlocking {
        val refreshed = CompletableDeferred<Unit>()
        val results = object : ResultRepository by FakeResultRepository() {
            override suspend fun refresh() { refreshed.complete(Unit) }
        }
        repo(results)
        withTimeout(5_000) { while (feed.unlockedIds.subscriptionCount.value == 0) kotlinx.coroutines.delay(10) }
        feed.unlockedIds.emit("wordle")
        withTimeout(5_000) { refreshed.await() }
    }
}
