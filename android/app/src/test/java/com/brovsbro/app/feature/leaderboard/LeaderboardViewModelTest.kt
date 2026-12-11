@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.leaderboard

import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeLeaderboardRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.model.ClanLeaderboard
import com.brovsbro.app.data.model.ClanLeaderboardEntry
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.model.PlayerLeaderboardEntry
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import com.brovsbro.app.testutil.StubAuthRepository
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

class LeaderboardViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val auth = StubAuthRepository() // user id "u-test"
    private val groups = FakeGroupRepository(auth, FakeResultRepository(), latencyMillis = 0)

    /** Records calls; points depend on the period so a stale board would be visible. */
    private class RecordingBoard : LeaderboardRepository {
        val calls = mutableListOf<String>()

        /** Where "u-test" is ranked; the page holds ranks 1..3. */
        var myRank = 2
        var failNext: Exception? = null

        private fun factor(p: Period) = when (p) { Period.DAY -> 1; Period.WEEK -> 10; Period.ALL -> 100 }

        private fun entry(rank: Int, period: Period, tag: String) = PlayerLeaderboardEntry(
            rank = rank,
            userId = if (rank == myRank) "u-test" else "$tag-$rank",
            displayName = if (rank == myRank) "tester" else "$tag$rank",
            points = (10 - rank) * factor(period),
            streakDays = rank,
        )

        private fun failIfAsked() {
            failNext?.let { failNext = null; throw it }
        }

        private fun board(period: Period, tag: String): PlayerLeaderboard {
            val page = (1..3).map { entry(it, period, tag) }
            // Outside the page: only `me` carries it.
            val me = if (myRank > 3) entry(myRank, period, tag) else page.firstOrNull { it.rank == myRank }
            return PlayerLeaderboard(period, page, me)
        }

        override suspend fun players(period: Period, limit: Int, offset: Int): PlayerLeaderboard {
            calls += "players:${period.apiValue}"
            failIfAsked()
            return board(period, "p")
        }

        override suspend fun clans(period: Period, limit: Int, offset: Int): ClanLeaderboard {
            calls += "clans:${period.apiValue}"
            failIfAsked()
            val entries = listOf("other", "g2", "g1").mapIndexed { i, id ->
                ClanLeaderboardEntry(
                    i + 1, id, "clan-$id", memberCount = 5, points = 100 - i, streakDays = 3,
                    isMine = id != "other",
                )
            }
            return ClanLeaderboard(period, entries, me = entries.firstOrNull { it.isMine })
        }

        override suspend fun groupBoard(groupId: String, period: Period): PlayerLeaderboard {
            calls += "group:$groupId:${period.apiValue}"
            failIfAsked()
            return board(period, groupId)
        }
    }

    private val board = RecordingBoard()

    private fun vm(repo: LeaderboardRepository = board, groupRepo: GroupRepository = groups) =
        LeaderboardViewModel(repo, groupRepo, auth)

    @Test
    fun `starts on all-time players`() = runTest {
        val vm = vm()
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals(LeaderboardTab.PLAYERS, s.tab)
        assertEquals(Period.ALL, s.period)
        assertEquals(listOf("players:all"), board.calls)
        assertEquals(listOf(1, 2, 3), s.rows.map { it.rank })
        assertEquals(listOf(1, 2, 3), s.rows.map { it.streakDays })
        assertEquals(listOf("g1", "g2"), s.groups.map { it.id })
    }

    @Test
    fun `period switch reloads the same board for the new period`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        assertEquals(900, vm.state.value.rows.first().points)

        vm.selectPeriod(Period.DAY)
        assertTrue(vm.state.value.isLoading)
        assertTrue(vm.state.value.rows.isEmpty()) // never show another period's numbers
        advanceUntilIdle()
        assertEquals(9, vm.state.value.rows.first().points)

        vm.selectPeriod(Period.WEEK)
        advanceUntilIdle()
        assertEquals(90, vm.state.value.rows.first().points)

        vm.selectPeriod(Period.WEEK) // same value: no reload
        advanceUntilIdle()
        assertEquals(listOf("players:all", "players:day", "players:week"), board.calls)
    }

    @Test
    fun `tab switch loads clans and my group with the current period`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.selectPeriod(Period.WEEK)
        advanceUntilIdle()

        vm.selectTab(LeaderboardTab.CLANS)
        advanceUntilIdle()
        assertEquals("clans:week", board.calls.last())
        assertEquals(listOf("c-other", "c-g2", "c-g1"), vm.state.value.rows.map { it.key })
        assertEquals("5 members", vm.state.value.rows.first().subtitle)

        vm.selectTab(LeaderboardTab.MY_GROUP)
        advanceUntilIdle()
        assertEquals("group:g1:week", board.calls.last())
        assertEquals("g1", vm.state.value.groupId)

        vm.selectPeriod(Period.DAY)
        advanceUntilIdle()
        assertEquals("group:g1:day", board.calls.last())

        vm.selectGroup("g2")
        advanceUntilIdle()
        assertEquals("group:g2:day", board.calls.last())
        assertTrue(vm.state.value.rows.first().key.startsWith("p-g2"))

        vm.selectTab(LeaderboardTab.PLAYERS)
        advanceUntilIdle()
        assertEquals("players:day", board.calls.last())
    }

    @Test
    fun `my row is highlighted and pinned when it is on the page`() = runTest {
        board.myRank = 2
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(listOf(false, true, false), s.rows.map { it.isMine })
        assertEquals("tester", s.rows[1].title)
        // Pinned is `me`; the screen only shows it when its key is not on screen.
        assertEquals(s.rows[1].key, s.pinned?.key)
    }

    @Test
    fun `my row outside the page comes from me`() = runTest {
        board.myRank = 57
        val vm = vm()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(3, s.rows.size)
        assertTrue(s.rows.none { it.isMine })
        val pinned = s.pinned
        assertNotNull(pinned)
        assertTrue(pinned!!.isMine)
        assertEquals(57, pinned.rank)
        assertEquals(57, pinned.streakDays)
        assertTrue(s.rows.none { it.key == pinned.key })
    }

    @Test
    fun `unranked me means nothing to pin`() = runTest {
        val unranked = object : LeaderboardRepository by board {
            override suspend fun players(period: Period, limit: Int, offset: Int) =
                board.players(period, limit, offset).copy(me = null)
        }
        val vm = vm(unranked)
        advanceUntilIdle()
        assertNull(vm.state.value.pinned)
        // Without `me` the row is still found by my user id.
        assertEquals(listOf(false, true, false), vm.state.value.rows.map { it.isMine })
    }

    @Test
    fun `clans I belong to are highlighted and my best one is pinned`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        vm.selectTab(LeaderboardTab.CLANS)
        advanceUntilIdle()

        val rows = vm.state.value.rows
        // The backend flags the clans I am in (g1 and g2, not "other") and sends my best one as `me`.
        assertEquals(listOf(false, true, true), rows.map { it.isMine })
        assertEquals("c-g2", vm.state.value.pinned?.key)
    }

    @Test
    fun `my group tab with no groups shows nothing to load`() = runTest {
        val none = object : GroupRepository by groups {
            override suspend fun myGroups(): List<GroupSummary> = emptyList()
        }
        val vm = vm(groupRepo = none)
        advanceUntilIdle()
        vm.selectTab(LeaderboardTab.MY_GROUP)
        advanceUntilIdle()

        val s = vm.state.value
        assertTrue(s.groups.isEmpty())
        assertNull(s.groupId)
        assertTrue(s.rows.isEmpty())
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertTrue(board.calls.none { it.startsWith("group:") })
    }

    @Test
    fun `failures show an error and retry recovers`() = runTest {
        board.failNext = LeaderboardException.Network()
        val vm = vm()
        advanceUntilIdle()
        assertEquals(LeaderboardError.NETWORK, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)

        vm.retry()
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(3, vm.state.value.rows.size)
    }

    @Test
    fun `a failed refresh keeps the board on screen`() = runTest {
        val vm = vm()
        advanceUntilIdle()
        board.failNext = LeaderboardException.Network()
        vm.refresh()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(3, vm.state.value.rows.size)
    }

    @Test
    fun `fake repository puts me outside the first page`() = runTest {
        val fake = FakeLeaderboardRepository(groups, auth, latencyMillis = 0)
        val players = fake.players(Period.ALL)
        assertEquals(50, players.entries.size)
        assertEquals(57, players.me?.rank)
        assertEquals("u-test", players.me?.userId)
        assertTrue(players.entries.none { it.userId == "u-test" })
        // Day < week < all, so the period tabs visibly change.
        assertTrue(fake.players(Period.DAY).entries.first().points < fake.players(Period.ALL).entries.first().points)
    }
}
