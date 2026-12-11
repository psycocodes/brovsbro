package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.data.model.ResultException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteResultRepositoryTest {
    private class MemoryQueue : PendingResultStore {
        val items = mutableListOf<PendingResult>()
        override suspend fun add(entry: PendingResult) { items += entry }
        override suspend fun all() = items.toList()
        override suspend fun remove(id: String) { items.removeAll { it.id == id } }
    }

    private val rig = ApiTestRig()
    private val queue = MemoryQueue()
    private var scheduled = 0
    private val session = MutableStateFlow<Session?>(Session("t", User("u1", "a@b.co", "aarav", 0, 0)))
    private var now = 1_000_000L

    // A cancelled scope keeps the sign-in collector from firing requests that would eat enqueued responses.
    private val idleScope = CoroutineScope(Job().apply { cancel() })

    @After
    fun tearDown() = rig.close()

    private fun repo(scope: CoroutineScope = idleScope) = RemoteResultRepository(
        api = rig.api,
        session = session,
        pending = queue,
        scheduler = { scheduled++ },
        scope = scope,
        timezoneId = { "Asia/Kolkata" },
        clock = { now },
    )

    private val wordle = CapturedResult("wordle", "Wordle 1,234 3/6", CaptureSource.SHARE_INTENT, 1_765_000_000_000)

    @Test
    fun `submit posts the captured result with the device zone, then refreshes completedToday`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse())
        rig.json(Fixtures.todayResults("wordle", "globle"))

        results.submit(wordle)

        val post = rig.request()
        assertEquals("POST", post.method)
        assertEquals("/results", post.url.encodedPath)
        assertEquals(
            """{"gameId":"wordle","text":"Wordle 1,234 3/6","source":"SHARE_INTENT","capturedAt":1765000000000,"timezone":"Asia/Kolkata"}""",
            post.body!!.utf8(),
        )
        val today = rig.request()
        assertEquals("/results/today", today.url.encodedPath)
        assertEquals("Asia/Kolkata", today.url.queryParameter("timezone"))
        assertEquals(setOf("wordle", "globle"), results.completedToday.value)
        assertEquals(0, scheduled)
    }

    @Test
    fun `submit returns the score, duplicate and unlock flags`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse(duplicate = true, unlocked = true))
        rig.json(Fixtures.todayResults("wordle"))
        val outcome = results.submit(wordle)
        assertEquals(SubmitOutcome.Accepted(score = 60, duplicate = true, chatUnlocked = true), outcome)
    }

    @Test
    fun `chat unlocks even if the refresh fails`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse(unlocked = true))
        rig.apiError(500, "INTERNAL")
        results.submit(wordle)
        assertEquals(setOf("wordle"), results.completedToday.value)
    }

    @Test
    fun `a duplicate counts as done`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse(accepted = true, duplicate = true))
        rig.json(Fixtures.todayResults("wordle"))
        results.submit(wordle)
        assertEquals(setOf("wordle"), results.completedToday.value)
    }

    @Test
    fun `an unparseable result that the server accepts unlocks chat`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse(accepted = true, reason = "UNPARSEABLE"))
        rig.json(Fixtures.todayResults("wordle"))
        results.submit(wordle)
        assertEquals(setOf("wordle"), results.completedToday.value)
    }

    @Test
    fun `a rejected result throws with the reason and unlocks nothing`() = runBlocking {
        val results = repo()
        rig.json(Fixtures.submitResponse(accepted = false, reason = "WRONG_PUZZLE", unlocked = false))
        val e = expectThrows<ResultException.Rejected> { results.submit(wordle) }
        assertEquals("WRONG_PUZZLE", e.reason)
        assertTrue(results.completedToday.value.isEmpty())
        assertEquals(1, rig.server.requestCount)
    }

    @Test
    fun `validation and auth failures map to typed errors and are not queued`() = runBlocking {
        val results = repo()
        rig.apiError(400, "VALIDATION_ERROR")
        expectThrows<ResultException.Invalid> { results.submit(wordle) }
        rig.apiError(500, "INTERNAL")
        expectThrows<ResultException.Network> { results.submit(wordle) }
        session.value = null
        expectThrows<ResultException.NotSignedIn> { results.submit(wordle) }
        assertTrue(queue.items.isEmpty())
        assertEquals(0, scheduled)
    }

    @Test
    fun `an IO failure queues the result and schedules a retry instead of failing`() = runBlocking {
        val results = repo()
        rig.server.close()

        assertEquals(SubmitOutcome.QueuedOffline, results.submit(wordle))

        assertEquals(1, queue.items.size)
        val queued = queue.items.single()
        assertEquals("u1", queued.userId)
        assertEquals("wordle", queued.request.gameId)
        assertEquals("Asia/Kolkata", queued.request.timezone)
        assertEquals(1_765_000_000_000, queued.request.capturedAt)
        assertEquals(1, scheduled)
        assertTrue(results.completedToday.value.isEmpty())
    }

    private suspend fun queueOne(userId: String = "u1", queuedAt: Long = now) =
        queue.add(PendingResult("p-$userId-$queuedAt", userId, wordle.toRequest("Asia/Kolkata"), queuedAt))

    @Test
    fun `flush sends queued results and refreshes`() = runBlocking {
        val results = repo()
        queueOne()
        rig.json(Fixtures.submitResponse())
        rig.json(Fixtures.todayResults("wordle"))

        assertTrue(results.flushPending())

        assertTrue(queue.items.isEmpty())
        assertEquals("/results", rig.request().url.encodedPath)
        assertEquals(setOf("wordle"), results.completedToday.value)
    }

    @Test
    fun `flush keeps entries while offline or the server is struggling, and asks for a retry`() = runBlocking {
        val results = repo()
        queueOne(queuedAt = now)
        rig.apiError(503, "INTERNAL")
        assertFalse(results.flushPending())
        assertEquals(1, queue.items.size)

        rig.server.close()
        assertFalse(results.flushPending())
        assertEquals(1, queue.items.size)
    }

    @Test
    fun `flush drops entries the server will never accept`() = runBlocking {
        val results = repo()
        queueOne()
        rig.apiError(400, "VALIDATION_ERROR")
        assertTrue(results.flushPending())
        assertTrue(queue.items.isEmpty())
    }

    @Test
    fun `flush leaves other users' entries alone and drops stale ones`() = runBlocking {
        val results = repo()
        queueOne(userId = "someone-else")
        queueOne(queuedAt = now - 3L * 24 * 60 * 60 * 1000)
        assertTrue(results.flushPending())
        assertEquals(listOf("someone-else"), queue.items.map { it.userId })
        assertEquals(0, rig.server.requestCount)
    }

    @Test
    fun `flush stops quietly after a 401 and keeps the entry for the next sign-in`() = runBlocking {
        val results = repo()
        queueOne()
        rig.apiError(401, "UNAUTHORIZED")
        assertTrue(results.flushPending())
        assertEquals(1, queue.items.size)
    }

    @Test
    fun `signing in loads today's results, signing out clears them`() = runBlocking {
        session.value = null
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val results = repo(scope)
            rig.json(Fixtures.todayResults("wordle"))
            session.value = Session("t", User("u1", "a@b.co", "aarav", 0, 0))
            withTimeout(5_000) { results.completedToday.first { it == setOf("wordle") } }

            session.value = null
            withTimeout(5_000) { results.completedToday.first { it.isEmpty() } }
            Unit
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a stored queue entry schedules a flush when its user is signed in`() = runBlocking {
        queueOne()
        rig.json("[]")
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            repo(scope)
            withTimeout(5_000) { while (scheduled == 0) kotlinx.coroutines.delay(20) }
        } finally {
            scope.cancel()
        }
    }
}
