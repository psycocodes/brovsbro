@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.today

import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import com.brovsbro.app.testutil.StubAuthRepository
import com.brovsbro.app.testutil.finish
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TodayViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val auth = StubAuthRepository()
    private val results = FakeResultRepository()
    private val games = FakeGameRepository()
    private val groups = FakeGroupRepository(auth, results, latencyMillis = 0)

    private fun vm(repo: GroupRepository = groups) = TodayViewModel(games, repo, results, auth)

    @Test
    fun `shows the union of my groups' games with the best group progress and my streak`() = runTest {
        val vm = vm()
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertTrue(s.hasGroups)
        assertEquals(7, s.streakDays)
        // Catalog order, restricted to games some group plays.
        assertEquals(
            listOf("wordle", "connections", "globle", "krillion", "minute-cryptic"),
            s.items.map { it.game.id },
        )
        // Hostel 4B 4/6 and Lab partners 2/3 tie on ratio; more people done wins.
        assertEquals("Hostel 4B 4/6", s.items.first { it.game.id == "wordle" }.groupProgress?.text)
        assertEquals("Hostel 4B 3/6", s.items.first { it.game.id == "connections" }.groupProgress?.text)
        assertEquals("Lab partners 1/3", s.items.first { it.game.id == "minute-cryptic" }.groupProgress?.text)
        assertTrue(s.items.none { it.done })
    }

    @Test
    fun `finishing a game flips done and updates group progress`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        results.finish("wordle")
        advanceUntilIdle()

        val wordle = vm.state.value.items.first { it.game.id == "wordle" }
        assertTrue(wordle.done)
        // Hostel 5/6 now loses to Lab partners 3/3 (everyone done).
        assertEquals("Lab partners 3/3", wordle.groupProgress?.text)
        assertFalse(vm.state.value.items.first { it.game.id == "globle" }.done)
    }

    @Test
    fun `falls back to the full catalog when I am in no groups`() = runTest {
        val noGroups = object : GroupRepository by groups {
            override suspend fun myGroups(): List<GroupSummary> = emptyList()
        }
        val vm = vm(noGroups)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.hasGroups)
        assertEquals(games.games().size, s.items.size)
        assertTrue(s.items.all { it.groupProgress == null })
    }

    @Test
    fun `groups failing to load still shows every game, flagged`() = runTest {
        val broken = object : GroupRepository by groups {
            override suspend fun myGroups(): List<GroupSummary> = throw GroupException.Network()
        }
        val vm = vm(broken)
        advanceUntilIdle()

        val s = vm.state.value
        assertTrue(s.groupsUnavailable)
        assertFalse(s.error)
        assertEquals(games.games().size, s.items.size)
    }

    @Test
    fun `joining a group on another screen shows up after refresh`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertTrue(vm.state.value.items.none { it.game.id == "worldle" })

        groups.create("Geo nerds", listOf("worldle"))
        vm.refresh()
        advanceUntilIdle()

        val worldle = vm.state.value.items.first { it.game.id == "worldle" }
        assertEquals("Geo nerds 0/1", worldle.groupProgress?.text)
    }
}
