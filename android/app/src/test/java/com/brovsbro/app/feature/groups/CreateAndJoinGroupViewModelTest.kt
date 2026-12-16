@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.groups

import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeResultRepository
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

class CreateAndJoinGroupViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val groups = FakeGroupRepository(
        StubAuthRepository(),
        FakeResultRepository(),
        latencyMillis = 0,
        newInviteCode = { "NEW123" },
    )

    @Test
    fun `create validates name and games before submitting`() = runTest {
        val vm = CreateGroupViewModel(groups, FakeGameRepository())
        advanceUntilIdle()
        assertFalse(vm.state.value.gamesLoading)
        assertTrue(vm.state.value.games.isNotEmpty())
        assertNull(vm.state.value.nameError) // untouched form shows no errors yet

        vm.submit()
        assertEquals(GroupError.INVALID_NAME, vm.state.value.nameError)
        assertEquals(GroupError.NO_GAMES, vm.state.value.gamesValidationError)
        assertFalse(vm.state.value.isSubmitting)

        vm.onNameChange("   ")
        vm.toggleGame("wordle")
        vm.submit()
        assertEquals(GroupError.INVALID_NAME, vm.state.value.nameError) // blank is not a name
        assertNull(vm.state.value.gamesValidationError)

        vm.onNameChange("Cousins")
        vm.toggleGame("wordle") // deselect
        vm.submit()
        assertEquals(GroupError.NO_GAMES, vm.state.value.gamesValidationError)
        assertNull(vm.state.value.createdGroupId)
        assertEquals(2, groups.myGroups().size) // nothing was created
    }

    @Test
    fun `create succeeds, keeps catalog order and the group shows up in the list`() = runTest {
        val vm = CreateGroupViewModel(groups, FakeGameRepository())
        advanceUntilIdle()
        vm.onNameChange("  Cousins ")
        vm.toggleGame("globle")
        vm.toggleGame("wordle") // tapped second, but wordle precedes globle in the catalog
        vm.submit()
        assertTrue(vm.state.value.isSubmitting)
        advanceUntilIdle()

        val id = vm.state.value.createdGroupId
        assertNotNull(id)
        val detail = groups.detail(id!!)
        assertEquals("Cousins", detail.name)
        assertEquals(listOf("wordle", "globle"), detail.gameIds)
        assertTrue(detail.createdByMe)
        assertEquals(1, detail.members.size)
        assertEquals("NEW123", detail.inviteCode)
        assertTrue(groups.myGroups().any { it.id == id && it.memberCount == 1 })

        vm.onCreatedHandled()
        assertNull(vm.state.value.createdGroupId)
    }

    @Test
    fun `join accepts a known code however it is typed`() = runTest {
        val vm = JoinGroupViewModel(groups)
        assertFalse(vm.state.value.canSubmit)

        vm.onCodeChange(" owl-9pn ")
        assertEquals("OWL9PN", vm.state.value.code)
        assertTrue(vm.state.value.canSubmit)
        vm.submit()
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("g3", s.joinedGroupId)
        assertNull(s.error)
        assertTrue(groups.myGroups().any { it.id == "g3" })
        assertEquals(4, groups.detail("g3").members.size)
    }

    @Test
    fun `an invite link prefills the code without joining`() = runTest {
        val vm = JoinGroupViewModel(groups, initialCode = "owl-9pn")
        assertEquals("OWL9PN", vm.state.value.code)
        assertTrue(vm.state.value.canSubmit)
        assertNull(vm.state.value.joinedGroupId)
        assertEquals(2, groups.myGroups().size)
    }

    @Test
    fun `join rejects an unknown code with an error that clears on edit`() = runTest {
        val vm = JoinGroupViewModel(groups)
        vm.onCodeChange("NOPE00")
        vm.submit()
        advanceUntilIdle()

        assertEquals(GroupError.INVALID_CODE, vm.state.value.error)
        assertNull(vm.state.value.joinedGroupId)
        assertFalse(vm.state.value.isLoading)
        assertEquals(2, groups.myGroups().size)

        vm.onCodeChange("NOPE01")
        assertNull(vm.state.value.error)
    }

    @Test
    fun `joining a group you are already in is a no-op`() = runTest {
        val vm = JoinGroupViewModel(groups)
        vm.onCodeChange("H4B7KQ")
        vm.submit()
        advanceUntilIdle()
        assertEquals("g1", vm.state.value.joinedGroupId)
        assertEquals(6, groups.detail("g1").members.size)
    }
}
