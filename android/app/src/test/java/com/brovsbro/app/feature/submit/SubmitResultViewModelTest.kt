package com.brovsbro.app.feature.submit

import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubmitResultViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class RecordingResults(
        private val failWith: Exception? = null,
        private val outcome: SubmitOutcome = SubmitOutcome.Accepted(score = 60, duplicate = false, chatUnlocked = true),
    ) : ResultRepository {
        val submitted = mutableListOf<CapturedResult>()
        override val completedToday: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override suspend fun submit(result: CapturedResult): SubmitOutcome {
            failWith?.let { throw it }
            submitted += result
            return outcome
        }
    }

    private val wordle = "Wordle 1,234 3/6\n\n🟨⬜⬜⬜⬜\n🟩🟩🟩🟩🟩"

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun vm(
        text: String,
        source: CaptureSource = CaptureSource.SHARE_INTENT,
        results: RecordingResults = RecordingResults(),
    ) = SubmitResultViewModel(text, source, FakeGameRepository(), results, clock = { 42L })

    @Test
    fun `known format preselects the game and hides the picker`() = runTest(dispatcher) {
        val vm = vm(wordle)
        assertTrue(vm.state.value.loading)
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.loading)
        assertEquals("wordle", state.selectedGameId)
        assertFalse(state.showPicker)
        assertTrue(state.canSubmit)
        assertEquals("wordle", state.games.first().id)
    }

    @Test
    fun `unknown text shows the picker and cannot submit until a game is chosen`() = runTest(dispatcher) {
        val vm = vm("some random text from a friend")
        advanceUntilIdle()

        assertNull(vm.state.value.selectedGameId)
        assertTrue(vm.state.value.showPicker)
        assertFalse(vm.state.value.canSubmit)

        vm.submit() // ignored: no game
        advanceUntilIdle()
        assertEquals(SubmitStatus.Idle, vm.state.value.status)

        vm.selectGame("krillion")
        assertEquals("krillion", vm.state.value.selectedGameId)
        assertFalse(vm.state.value.showPicker)
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun `ambiguous text lists the matches first and needs a choice`() = runTest(dispatcher) {
        val vm = vm("Wordle 1,234 3/6\n🟩🟩🟩🟩🟩\n\nConnections\nPuzzle #612\n🟨🟨🟨🟨")
        advanceUntilIdle()

        val state = vm.state.value
        assertNull(state.selectedGameId)
        assertTrue(state.showPicker)
        assertEquals(setOf("wordle", "connections"), state.games.take(2).map { it.id }.toSet())
    }

    @Test
    fun `selecting an unknown game id is ignored`() = runTest(dispatcher) {
        val vm = vm(wordle)
        advanceUntilIdle()
        vm.selectGame("does-not-exist")
        assertEquals("wordle", vm.state.value.selectedGameId)
    }

    @Test
    fun `change reopens the picker`() = runTest(dispatcher) {
        val vm = vm(wordle)
        advanceUntilIdle()
        vm.requestPicker()
        assertTrue(vm.state.value.showPicker)
        vm.selectGame("connections")
        assertFalse(vm.state.value.showPicker)
        assertEquals("connections", vm.state.value.selectedGameId)
    }

    @Test
    fun `submit sends a captured result with the intake source`() = runTest(dispatcher) {
        val results = RecordingResults()
        val vm = vm(wordle, CaptureSource.PASTE, results)
        advanceUntilIdle()

        vm.submit()
        assertEquals(SubmitStatus.Submitting, vm.state.value.status)
        advanceUntilIdle()

        assertEquals(
            SubmitStatus.Submitted(SubmitOutcome.Accepted(score = 60, duplicate = false, chatUnlocked = true)),
            vm.state.value.status,
        )
        assertEquals(listOf(CapturedResult("wordle", wordle, CaptureSource.PASTE, 42L)), results.submitted)
        assertFalse(vm.state.value.canSubmit)
    }

    @Test
    fun `outcome texts for score, duplicate, no score and offline`() {
        assertEquals("Submitted · 85 pts", SubmitOutcome.Accepted(85, duplicate = false, chatUnlocked = true).summary())
        assertEquals("Already submitted", SubmitOutcome.Accepted(85, duplicate = true, chatUnlocked = true).summary())
        assertEquals("Submitted", SubmitOutcome.Accepted(null, duplicate = false, chatUnlocked = true).summary())
        assertEquals("Saved — will send when you're back online", SubmitOutcome.QueuedOffline.summary())
        assertTrue(SubmitOutcome.Accepted(1, duplicate = false, chatUnlocked = true).unlocksChat)
        assertFalse(SubmitOutcome.Accepted(1, duplicate = false, chatUnlocked = false).unlocksChat)
        assertFalse(SubmitOutcome.QueuedOffline.unlocksChat)
    }

    @Test
    fun `a queued submit ends in the submitted state with the offline outcome`() = runTest(dispatcher) {
        val vm = vm(wordle, results = RecordingResults(outcome = SubmitOutcome.QueuedOffline))
        advanceUntilIdle()

        vm.submit()
        advanceUntilIdle()

        assertEquals(SubmitStatus.Submitted(SubmitOutcome.QueuedOffline), vm.state.value.status)
        assertFalse(vm.state.value.canSubmit)
    }

    @Test
    fun `submitting twice only sends once`() = runTest(dispatcher) {
        val results = RecordingResults()
        val vm = vm(wordle, results = results)
        advanceUntilIdle()

        vm.submit()
        vm.submit()
        advanceUntilIdle()
        vm.submit()
        advanceUntilIdle()

        assertEquals(1, results.submitted.size)
    }

    @Test
    fun `failed submit shows the error and can be retried`() = runTest(dispatcher) {
        val vm = vm(wordle, results = RecordingResults(failWith = IllegalStateException("offline")))
        advanceUntilIdle()

        vm.submit()
        advanceUntilIdle()

        assertEquals(SubmitStatus.Failed("offline"), vm.state.value.status)
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun `blank text cannot be submitted`() = runTest(dispatcher) {
        val results = RecordingResults()
        val vm = vm("", results = results)
        advanceUntilIdle()
        vm.selectGame("wordle")
        vm.submit()
        advanceUntilIdle()
        assertTrue(results.submitted.isEmpty())
        assertFalse(vm.state.value.canSubmit)
    }
}
