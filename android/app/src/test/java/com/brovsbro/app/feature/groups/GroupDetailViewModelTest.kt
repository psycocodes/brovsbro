@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.groups

import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeLeaderboardRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import com.brovsbro.app.testutil.StubAuthRepository
import com.brovsbro.app.testutil.finish
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GroupDetailViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val results = FakeResultRepository()
    private val groups = FakeGroupRepository(StubAuthRepository(), results, latencyMillis = 0)

    private fun vm(groupId: String, repo: GroupRepository = groups) = GroupDetailViewModel(
        groupId, repo, FakeLeaderboardRepository(repo), FakeGameRepository(), results,
    )

    @Test
    fun `loads members, per-game progress and the group board`() = runTest {
        val vm = vm("g1")
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        val detail = s.detail!!
        assertEquals("Hostel 4B", detail.name)
        assertEquals(6, detail.members.size)
        assertEquals("H4B7KQ", detail.inviteCode)
        assertFalse(detail.createdByMe)
        assertEquals("tester", detail.members.first { it.isMe }.displayName)
        assertEquals(4, detail.members.first { it.displayName == "aarav" }.doneToday)

        assertEquals(listOf("wordle", "connections", "globle", "krillion"), s.games.map { it.game.id })
        val wordle = s.games.first { it.game.id == "wordle" }.progress
        assertEquals(4, wordle.membersDone)
        assertEquals(6, wordle.membersTotal)
        assertFalse(wordle.done)

        assertEquals(6, s.board.size)
        assertEquals((1..6).toList(), s.board.map { it.rank })
    }

    @Test
    fun `finishing a game updates the counts`() = runTest {
        val vm = vm("g1")
        advanceUntilIdle()
        results.finish("wordle")
        advanceUntilIdle()

        val s = vm.state.value
        val wordle = s.games.first { it.game.id == "wordle" }.progress
        assertTrue(wordle.done)
        assertEquals(5, wordle.membersDone)
        assertEquals(1, s.detail!!.members.first { it.isMe }.doneToday)
    }

    @Test
    fun `creator can toggle clan and change games`() = runTest {
        val vm = vm("g2")
        advanceUntilIdle()
        assertTrue(vm.state.value.detail!!.createdByMe)
        assertFalse(vm.state.value.detail!!.isClan)

        vm.setClan(true)
        advanceUntilIdle()
        assertTrue(vm.state.value.detail!!.isClan)
        assertTrue(groups.myGroups().first { it.id == "g2" }.isClan)

        vm.setGames(listOf("wordle", "globle", "worldle"))
        advanceUntilIdle()
        assertEquals(listOf("wordle", "globle", "worldle"), vm.state.value.games.map { it.game.id })
        assertNull(vm.state.value.actionError)
    }

    @Test
    fun `non-creator edits are rejected and surface an action error`() = runTest {
        val vm = vm("g1")
        advanceUntilIdle()
        vm.setClan(false)
        advanceUntilIdle()

        assertEquals(GroupError.NOT_CREATOR, vm.state.value.actionError)
        assertTrue(vm.state.value.detail!!.isClan) // unchanged
        assertFalse(vm.state.value.isWorking)
        vm.dismissActionError()
        assertNull(vm.state.value.actionError)
    }

    @Test
    fun `creator renames the group and blank names are rejected locally`() = runTest {
        val vm = vm("g2")
        advanceUntilIdle()

        vm.rename("   ")
        assertEquals(GroupError.INVALID_NAME, vm.state.value.actionError)
        vm.dismissActionError()

        vm.rename("  Study crew ")
        advanceUntilIdle()

        assertNull(vm.state.value.actionError)
        assertEquals("Study crew", vm.state.value.detail!!.name)
        assertEquals("Study crew", groups.detail("g2").name)
    }

    @Test
    fun `non-creator rename is rejected`() = runTest {
        val vm = vm("g1")
        advanceUntilIdle()
        vm.rename("Mine now")
        advanceUntilIdle()
        assertEquals(GroupError.NOT_CREATOR, vm.state.value.actionError)
        assertEquals("Hostel 4B", vm.state.value.detail!!.name)
    }

    @Test
    fun `emptying the games list is rejected`() = runTest {
        val vm = vm("g2")
        advanceUntilIdle()
        vm.setGames(emptyList())
        advanceUntilIdle()
        assertEquals(GroupError.NO_GAMES, vm.state.value.actionError)
        assertEquals(2, vm.state.value.games.size)
    }

    @Test
    fun `non-creator can leave, creator cannot`() = runTest {
        val member = vm("g1")
        advanceUntilIdle()
        member.leave()
        advanceUntilIdle()
        assertTrue(member.state.value.left)
        assertNull(groups.myGroups().firstOrNull { it.id == "g1" })

        val creator = vm("g2")
        advanceUntilIdle()
        creator.leave()
        advanceUntilIdle()
        assertFalse(creator.state.value.left)
        assertEquals(GroupError.CREATOR_CANNOT_LEAVE, creator.state.value.actionError)
    }

    @Test
    fun `unknown group shows an error state, and retry recovers`() = runTest {
        var broken = true
        val flaky = object : GroupRepository by groups {
            override suspend fun detail(groupId: String): GroupDetail {
                if (broken) throw GroupException.Network()
                return groups.detail(groupId)
            }
        }
        val vm = vm("g1", flaky)
        advanceUntilIdle()
        assertEquals(GroupError.NETWORK, vm.state.value.error)
        assertNull(vm.state.value.detail)
        assertFalse(vm.state.value.isLoading)

        broken = false
        vm.refresh()
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertNotNull(vm.state.value.detail)

        val missing = vm("nope")
        advanceUntilIdle()
        assertEquals(GroupError.NOT_FOUND, missing.state.value.error)
    }
}
