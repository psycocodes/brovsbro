@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.chat

import com.brovsbro.app.data.fake.FakeChatRepository
import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.model.MAX_CHAT_LENGTH
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import com.brovsbro.app.testutil.StubAuthRepository
import com.brovsbro.app.testutil.finish
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ChatViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val auth = StubAuthRepository() // user id "u-test"
    private val results = FakeResultRepository()
    private val groups = FakeGroupRepository(auth, results, latencyMillis = 0)

    // Timer off (tests call receive()), no latency, small pages so pagination is easy to hit.
    private val chat = FakeChatRepository(
        results, auth, groups, incomingEveryMillis = 0, latencyMillis = 0, pageSize = 4,
    )

    // Wordle is played by my groups g1 and g2; Krillion only by g1; Worldle by none.
    private fun vm(gameId: String = "wordle", repo: ChatRepository = chat) =
        ChatViewModel(gameId, repo, groups, FakeGameRepository(), results, auth)

    @Test
    fun `chat is locked until the game is finished, then opens by itself`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertFalse(vm.state.value.isLoading)
        assertTrue(vm.state.value.locked)
        assertTrue(vm.state.value.messages.isEmpty())

        // Sending is a no-op while locked.
        vm.onDraftChange("hi")
        vm.send()
        advanceUntilIdle()
        assertFalse(vm.state.value.isSending)
        assertEquals("hi", vm.state.value.draft)

        results.finish("wordle")
        advanceUntilIdle()
        val s = vm.state.value
        assertFalse(s.locked)
        assertEquals(4, s.messages.size) // newest page only
        assertEquals("riya", s.messages.last().displayName) // newest at the bottom
        assertEquals("Wordle", s.gameName)
    }

    @Test
    fun `other games stay locked when one is finished`() = runTest {
        results.finish("connections")
        val vm = vm("wordle")
        advanceUntilIdle()
        assertTrue(vm.state.value.locked)
    }

    @Test
    fun `scope tabs follow my groups that play this game`() = runTest {
        results.finish("wordle")
        results.finish("krillion")
        results.finish("worldle")

        val wordle = vm("wordle")
        val krillion = vm("krillion")
        val worldle = vm("worldle")
        advanceUntilIdle()

        assertEquals(listOf("g1", "g2"), wordle.state.value.groups.map { it.id })
        assertEquals(ChatScope.GROUP, wordle.state.value.scope)
        assertEquals("g1", wordle.state.value.groupId)

        assertEquals(listOf("g1"), krillion.state.value.groups.map { it.id })

        // No group plays Worldle: Group tab hidden, straight to Global.
        assertFalse(worldle.state.value.hasGroupTab)
        assertEquals(ChatScope.GLOBAL, worldle.state.value.scope)
        assertTrue(worldle.state.value.messages.all { it.scope == ChatScope.GLOBAL && it.groupId == null })
        assertTrue(worldle.state.value.messages.isNotEmpty())
    }

    @Test
    fun `switching scope and group swaps the room`() = runTest {
        results.finish("wordle")
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.state.value.messages.all { it.scope == ChatScope.GROUP && it.groupId == "g1" })

        chat.receive("wordle", ChatScope.GROUP, "g1", "kai", "only in g1")
        advanceUntilIdle()
        assertEquals("only in g1", vm.state.value.messages.last().text)

        vm.selectScope(ChatScope.GLOBAL)
        advanceUntilIdle()
        assertEquals(ChatScope.GLOBAL, vm.state.value.scope)
        assertTrue(vm.state.value.messages.all { it.scope == ChatScope.GLOBAL })
        assertTrue(vm.state.value.messages.none { it.text == "only in g1" })

        vm.selectGroup("g2")
        advanceUntilIdle()
        assertEquals(ChatScope.GROUP, vm.state.value.scope)
        assertEquals("g2", vm.state.value.groupId)
        assertTrue(vm.state.value.messages.all { it.groupId == "g2" })

        vm.selectScope(ChatScope.GROUP) // back to g2, no change
        vm.selectGroup("g1")
        advanceUntilIdle()
        assertEquals("only in g1", vm.state.value.messages.last().text)
    }

    @Test
    fun `scope switch is ignored when there are no groups`() = runTest {
        results.finish("worldle")
        val vm = vm("worldle")
        advanceUntilIdle()
        vm.selectScope(ChatScope.GROUP)
        advanceUntilIdle()
        assertEquals(ChatScope.GLOBAL, vm.state.value.scope)
    }

    @Test
    fun `incoming messages are appended at the bottom`() = runTest {
        results.finish("wordle")
        val vm = vm()
        advanceUntilIdle()
        val before = vm.state.value.messages.size

        chat.receive("wordle", ChatScope.GROUP, "g1", "aarav", "hello from outside")
        advanceUntilIdle()

        val messages = vm.state.value.messages
        assertEquals(before + 1, messages.size)
        assertEquals("hello from outside", messages.last().text)
        assertEquals("aarav", messages.last().displayName)
        assertFalse(messages.last().userId == vm.state.value.myUserId)
    }

    @Test
    fun `send posts the trimmed text once and clears the draft`() = runTest {
        results.finish("wordle")
        val vm = vm()
        advanceUntilIdle()
        val before = vm.state.value.messages.size

        vm.onDraftChange("   gg everyone  ")
        assertTrue(vm.state.value.canSend)
        vm.send()
        assertTrue(vm.state.value.isSending)
        assertFalse(vm.state.value.canSend) // no double send while in flight
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isSending)
        assertEquals("", s.draft)
        assertNull(s.sendError)
        assertEquals(before + 1, s.messages.size) // the room echo and the send result are one message
        val mine = s.messages.last()
        assertEquals("gg everyone", mine.text)
        assertEquals(s.myUserId, mine.userId)
        assertEquals("g1", mine.groupId)
    }

    @Test
    fun `blank drafts cannot be sent and long drafts are capped`() = runTest {
        results.finish("wordle")
        val vm = vm()
        advanceUntilIdle()
        val before = vm.state.value.messages.size

        vm.onDraftChange("   ")
        assertFalse(vm.state.value.canSend)
        vm.send()
        advanceUntilIdle()
        assertEquals(before, vm.state.value.messages.size)

        vm.onDraftChange("x".repeat(MAX_CHAT_LENGTH + 50))
        assertEquals(MAX_CHAT_LENGTH, vm.state.value.draft.length)
        assertTrue(vm.state.value.canSend)
    }

    @Test
    fun `a locked or failed send keeps the draft and shows an inline error`() = runTest {
        results.finish("wordle")
        var failure: ChatException = ChatException.RateLimited(3)
        val flaky = object : ChatRepository by chat {
            override suspend fun send(gameId: String, scope: ChatScope, groupId: String?, text: String): ChatMessage =
                throw failure
        }
        val vm = vm(repo = flaky)
        advanceUntilIdle()

        vm.onDraftChange("too fast")
        vm.send()
        advanceUntilIdle()
        assertEquals(ChatError.RATE_LIMITED, vm.state.value.sendError)
        assertEquals("too fast", vm.state.value.draft)
        assertFalse(vm.state.value.isSending)
        assertFalse(vm.state.value.locked)

        // Typing clears the error.
        vm.onDraftChange("too fast!")
        assertNull(vm.state.value.sendError)

        // The backend can re-lock us (e.g. the day rolled over).
        failure = ChatException.Locked()
        vm.send()
        advanceUntilIdle()
        assertEquals(ChatError.LOCKED, vm.state.value.sendError)
        assertTrue(vm.state.value.locked)
    }

    @Test
    fun `load older prepends pages until the backend says there is no more`() = runTest {
        results.finish("wordle")
        val vm = vm()
        advanceUntilIdle()
        assertEquals(4, vm.state.value.messages.size)
        assertTrue(vm.state.value.hasMore)
        val newest = vm.state.value.messages.last().id

        vm.loadOlder()
        assertTrue(vm.state.value.isLoadingOlder)
        advanceUntilIdle()
        assertEquals(8, vm.state.value.messages.size)
        assertTrue(vm.state.value.hasMore)
        assertEquals(newest, vm.state.value.messages.last().id) // the bottom did not move

        vm.loadOlder()
        advanceUntilIdle()
        val ids = vm.state.value.messages.map { it.id.toLong() }
        assertEquals(12, ids.size)
        assertEquals(ids.sorted(), ids) // oldest first, no duplicates
        assertFalse(vm.state.value.hasMore)

        vm.loadOlder() // nothing left: no call, no change
        advanceUntilIdle()
        assertEquals(12, vm.state.value.messages.size)
    }

    @Test
    fun `a room that cannot be opened shows an error and retry recovers`() = runTest {
        results.finish("wordle")
        var broken = true
        val flaky = object : ChatRepository by chat {
            override fun messages(gameId: String, scope: ChatScope, groupId: String?): Flow<List<ChatMessage>> =
                if (broken) flow { throw ChatException.Network() } else chat.messages(gameId, scope, groupId)
        }
        val vm = vm(repo = flaky)
        advanceUntilIdle()
        assertEquals(ChatError.NETWORK, vm.state.value.roomError)
        assertFalse(vm.state.value.isRoomLoading)
        assertFalse(vm.state.value.locked)

        broken = false
        vm.retry()
        advanceUntilIdle()
        assertNull(vm.state.value.roomError)
        assertEquals(4, vm.state.value.messages.size)
    }

    @Test
    fun `a server side CHAT_LOCKED on the live feed locks the screen`() = runTest {
        results.finish("wordle")
        val lockedByServer = object : ChatRepository by chat {
            override fun messages(gameId: String, scope: ChatScope, groupId: String?): Flow<List<ChatMessage>> =
                flow { throw ChatException.Locked() }
        }
        val vm = vm(repo = lockedByServer)
        advanceUntilIdle()
        assertTrue(vm.state.value.locked)
        assertNull(vm.state.value.roomError)
    }
}
