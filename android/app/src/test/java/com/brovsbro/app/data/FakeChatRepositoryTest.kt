@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.data

import com.brovsbro.app.data.fake.FakeChatRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.testutil.StubAuthRepository
import com.brovsbro.app.testutil.expectThrows
import com.brovsbro.app.testutil.finish
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeChatRepositoryTest {
    private val auth = StubAuthRepository()
    private val results = FakeResultRepository()
    private val groups = FakeGroupRepository(auth, results, latencyMillis = 0)

    private fun repo(incomingEveryMillis: Long = 0) = FakeChatRepository(
        results, auth, groups, incomingEveryMillis = incomingEveryMillis, latencyMillis = 0, pageSize = 4,
    )

    @Test
    fun `everything is locked until the game is finished`() = runTest {
        val chat = repo()
        expectThrows<ChatException.Locked> { chat.messages("wordle", ChatScope.GLOBAL, null).first() }
        expectThrows<ChatException.Locked> { chat.send("wordle", ChatScope.GLOBAL, null, "hi") }
        expectThrows<ChatException.Locked> { chat.loadOlder("wordle", ChatScope.GLOBAL, null, null) }

        results.finish("wordle")
        assertEquals(4, chat.messages("wordle", ChatScope.GLOBAL, null).first().size)
        // Finishing one game does not unlock another.
        expectThrows<ChatException.Locked> { chat.messages("globle", ChatScope.GLOBAL, null).first() }
    }

    @Test
    fun `group rooms need membership`() = runTest {
        results.finish("wordle")
        val chat = repo()
        expectThrows<ChatException.NotMember> { chat.messages("wordle", ChatScope.GROUP, "g3").first() } // not joined
        assertEquals(4, chat.messages("wordle", ChatScope.GROUP, "g1").first().size)
    }

    @Test
    fun `send validates and stores the message`() = runTest {
        results.finish("wordle")
        val chat = repo()
        expectThrows<ChatException.InvalidMessage> { chat.send("wordle", ChatScope.GLOBAL, null, "   ") }
        val sent = chat.send("wordle", ChatScope.GLOBAL, null, "  hello ")
        assertEquals("hello", sent.text)
        assertEquals("u-test", sent.userId)
        assertEquals(sent, chat.messages("wordle", ChatScope.GLOBAL, null).first().last())
    }

    @Test
    fun `pages walk back with the before cursor`() = runTest {
        results.finish("wordle")
        val chat = repo()
        val window = chat.messages("wordle", ChatScope.GLOBAL, null).first()
        val first = chat.loadOlder("wordle", ChatScope.GLOBAL, null, null)
        assertEquals(4, first.messages.size)
        // Newest first, and strictly older than the live window.
        assertEquals(first.messages.map { it.id.toLong() }.sortedDescending(), first.messages.map { it.id.toLong() })
        assertTrue(first.messages.first().id.toLong() < window.first().id.toLong())
        val second = chat.loadOlder("wordle", ChatScope.GLOBAL, null, first.nextBefore)
        assertEquals(4, second.messages.size)
        assertNull(second.nextBefore)
    }

    @Test
    fun `incoming messages arrive on a timer while the feed is collected`() = runTest {
        results.finish("wordle")
        val chat = repo(incomingEveryMillis = 1_000)
        val seen = mutableListOf<List<ChatMessage>>()
        backgroundScope.launch { chat.messages("wordle", ChatScope.GLOBAL, null).collect { seen += it } }
        runCurrent()
        assertEquals(4, seen.last().size)

        advanceTimeBy(2_500)
        runCurrent()
        assertEquals(6, seen.last().size)
    }
}
