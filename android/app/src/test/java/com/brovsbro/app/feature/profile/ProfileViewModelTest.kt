@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.profile

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.MAX_DISPLAY_NAME_LENGTH
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private val me = User("u1", "a@b.co", "aarav", streakDays = 5, totalPoints = 250)

    /** Auth double: a settable session, a scripted failure for the name update, and call counters. */
    private class ScriptedAuth(user: User?) : AuthRepository {
        private val _session = MutableStateFlow(user?.let { Session("tok", it) })
        override val session: StateFlow<Session?> = _session
        override val sessionRestored: StateFlow<Boolean> = MutableStateFlow(true)

        var meFailure: Exception? = null
        var updateFailure: Exception? = null
        var meCalls = 0
        val renamedTo = mutableListOf<String>()
        var signedOut = false

        override suspend fun startSignIn(email: String) = Unit
        override suspend fun verify(email: String, code: String) = Unit
        override suspend fun signInWithGoogle(idToken: String) = Unit
        override suspend fun signOut() {
            signedOut = true
            _session.value = null
        }
        override suspend fun me(): User {
            meCalls++
            meFailure?.let { throw it }
            return _session.value!!.user
        }
        override suspend fun updateDisplayName(name: String): User {
            updateFailure?.let { throw it }
            renamedTo += name
            val updated = _session.value!!.user.copy(displayName = name)
            _session.value = Session("tok", updated)
            return updated
        }
    }

    @Test
    fun `shows the signed-in user and refreshes it from the backend`() = runTest {
        val auth = ScriptedAuth(me)
        val vm = ProfileViewModel(auth)
        advanceUntilIdle()

        assertEquals(me, vm.state.value.user)
        assertEquals("aarav", vm.state.value.displayedName)
        assertEquals(1, auth.meCalls)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a failed refresh keeps the cached user`() = runTest {
        val auth = ScriptedAuth(me).apply { meFailure = AuthException.Network() }
        val vm = ProfileViewModel(auth)
        advanceUntilIdle()

        assertEquals(me, vm.state.value.user)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `save is only possible for a changed, non-blank name within the limit`() = runTest {
        val vm = ProfileViewModel(ScriptedAuth(me))
        advanceUntilIdle()
        assertFalse(vm.state.value.canSave) // untouched

        vm.onNameChange("aarav")
        assertFalse(vm.state.value.canSave) // same as stored
        vm.onNameChange("   ")
        assertFalse(vm.state.value.canSave)
        vm.onNameChange("Aarav K")
        assertTrue(vm.state.value.canSave)

        vm.onNameChange("x".repeat(MAX_DISPLAY_NAME_LENGTH + 10))
        assertEquals(MAX_DISPLAY_NAME_LENGTH, vm.state.value.displayedName.length) // capped, still valid
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun `saving trims the name, updates the user and drops the draft`() = runTest {
        val auth = ScriptedAuth(me)
        val vm = ProfileViewModel(auth)
        advanceUntilIdle()

        vm.onNameChange("  Aarav K  ")
        vm.saveName()
        assertTrue(vm.state.value.isSaving)
        advanceUntilIdle()

        assertEquals(listOf("Aarav K"), auth.renamedTo)
        val s = vm.state.value
        assertFalse(s.isSaving)
        assertNull(s.nameDraft)
        assertEquals("Aarav K", s.user?.displayName)
        assertNull(s.error)
    }

    @Test
    fun `save failures map to errors and keep the draft`() = runTest {
        val auth = ScriptedAuth(me)
        val vm = ProfileViewModel(auth)
        advanceUntilIdle()
        vm.onNameChange("Aarav K")

        auth.updateFailure = AuthException.InvalidDisplayName()
        vm.saveName()
        advanceUntilIdle()
        assertEquals(ProfileError.INVALID_NAME, vm.state.value.error)
        assertEquals("Aarav K", vm.state.value.nameDraft)
        assertFalse(vm.state.value.isSaving)

        auth.updateFailure = AuthException.Network()
        vm.saveName()
        advanceUntilIdle()
        assertEquals(ProfileError.NETWORK, vm.state.value.error)

        auth.updateFailure = IllegalStateException("boom")
        vm.saveName()
        advanceUntilIdle()
        assertEquals(ProfileError.UNKNOWN, vm.state.value.error)

        vm.onNameChange("Aarav L") // typing clears the error
        assertNull(vm.state.value.error)
    }

    @Test
    fun `sign out clears the session and the user`() = runTest {
        val auth = ScriptedAuth(me)
        val vm = ProfileViewModel(auth)
        advanceUntilIdle()

        vm.signOut()
        advanceUntilIdle()

        assertTrue(auth.signedOut)
        assertNull(vm.state.value.user)
        assertFalse(vm.state.value.canSave)
    }

    @Test
    fun `sign out also clears the google state`() = runTest {
        var cleared = 0
        val auth = ScriptedAuth(me)
        val vm = ProfileViewModel(auth, clearGoogleState = { cleared++ })
        advanceUntilIdle()

        vm.signOut()
        advanceUntilIdle()

        assertEquals(1, cleared)
        assertTrue(auth.signedOut)
    }
}
