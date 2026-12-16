@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.auth

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.testutil.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SignInViewModelGoogleTest {
    @get:Rule val main = MainDispatcherRule()

    /** Hands out [result] (or waits on [gate] first); counts how often the sheet was opened. */
    private class FakeGoogle(
        var result: GoogleSignInResult = GoogleSignInResult.Success("id-token"),
        var gate: CompletableDeferred<Unit>? = null,
    ) : GoogleSignInClient {
        var signInCalls = 0
        override suspend fun signIn(): GoogleSignInResult {
            signInCalls++
            gate?.await()
            return result
        }
        override suspend fun clearState() = Unit
    }

    private class GoogleAuth(var failure: Exception? = null) : AuthRepository {
        val tokens = mutableListOf<String>()
        private val _session = MutableStateFlow<Session?>(null)
        override val session: StateFlow<Session?> = _session
        override val sessionRestored: StateFlow<Boolean> = MutableStateFlow(true)
        override suspend fun startSignIn(email: String) = Unit
        override suspend fun verify(email: String, code: String) = Unit
        override suspend fun signInWithGoogle(idToken: String) {
            tokens += idToken
            failure?.let { throw it }
            _session.value = Session("tok", User("u1", "a@b.co", "aarav", 0, 0))
        }
        override suspend fun signOut() = Unit
        override suspend fun me(): User = throw AuthException.NotSignedIn()
        override suspend fun updateDisplayName(name: String): User = throw AuthException.NotSignedIn()
    }

    private fun vm(auth: AuthRepository = GoogleAuth(), enabled: Boolean = true, debug: Boolean = true) =
        SignInViewModel(auth, googleEnabled = enabled, emailFallbackAllowed = debug)

    @Test
    fun `success exchanges the id token and signs in`() = runTest {
        val auth = GoogleAuth()
        val vm = vm(auth)

        vm.signInWithGoogle(FakeGoogle())
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        assertEquals(listOf("id-token"), auth.tokens)
        assertTrue(auth.session.value != null)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `cancelling the sheet is silent and does not call the backend`() = runTest {
        val auth = GoogleAuth()
        val vm = vm(auth)

        vm.signInWithGoogle(FakeGoogle(GoogleSignInResult.Cancelled))
        advanceUntilIdle()

        assertTrue(auth.tokens.isEmpty())
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `no google account shows its own message`() = runTest {
        val auth = GoogleAuth()
        val vm = vm(auth)

        vm.signInWithGoogle(FakeGoogle(GoogleSignInResult.NoAccount))
        advanceUntilIdle()

        assertEquals(SignInError.GOOGLE_NO_ACCOUNT, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
        assertTrue(auth.tokens.isEmpty())
    }

    @Test
    fun `a failed google step shows a generic google error`() = runTest {
        val vm = vm()
        vm.signInWithGoogle(FakeGoogle(GoogleSignInResult.Failed))
        advanceUntilIdle()
        assertEquals(SignInError.GOOGLE_FAILED, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun `an unexpected exception from the client is a google failure, not a crash`() = runTest {
        val vm = vm()
        val throwing = object : GoogleSignInClient {
            override suspend fun signIn(): GoogleSignInResult = throw IllegalStateException("boom")
            override suspend fun clearState() = Unit
        }
        vm.signInWithGoogle(throwing)
        advanceUntilIdle()
        assertEquals(SignInError.GOOGLE_FAILED, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun `backend failures map to network, not configured and rejected`() = runTest {
        val cases = listOf(
            AuthException.Network() to SignInError.NETWORK,
            AuthException.GoogleNotConfigured() to SignInError.GOOGLE_NOT_CONFIGURED,
            AuthException.InvalidGoogleToken() to SignInError.GOOGLE_FAILED,
        )
        for ((failure, expected) in cases) {
            val vm = vm(GoogleAuth(failure))
            vm.signInWithGoogle(FakeGoogle())
            advanceUntilIdle()
            assertEquals(failure.javaClass.simpleName, expected, vm.state.value.error)
            assertFalse(vm.state.value.isLoading)
        }
    }

    @Test
    fun `a second tap while loading is ignored`() = runTest {
        val auth = GoogleAuth()
        val vm = vm(auth)
        val google = FakeGoogle(gate = CompletableDeferred())

        vm.signInWithGoogle(google)
        vm.signInWithGoogle(google)
        runCurrent()
        assertEquals(1, google.signInCalls)
        assertFalse(vm.state.value.canTryGoogle)

        google.gate!!.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("id-token"), auth.tokens)
        assertTrue(vm.state.value.canTryGoogle)
    }

    @Test
    fun `an error clears when trying again`() = runTest {
        val vm = vm()
        vm.signInWithGoogle(FakeGoogle(GoogleSignInResult.Failed))
        advanceUntilIdle()
        assertEquals(SignInError.GOOGLE_FAILED, vm.state.value.error)

        vm.signInWithGoogle(FakeGoogle(gate = CompletableDeferred()))
        assertNull(vm.state.value.error)
    }

    @Test
    fun `without a client id google does nothing and the email flow is the screen`() = runTest {
        val google = FakeGoogle()
        val vm = vm(enabled = false)

        assertTrue(vm.state.value.showEmailFlow)
        assertFalse(vm.state.value.googleEnabled)
        vm.signInWithGoogle(google)
        advanceUntilIdle()
        assertEquals(0, google.signInCalls)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun `with a client id google is the screen and email is opt-in`() = runTest {
        val vm = vm()
        assertTrue(vm.state.value.googleEnabled)
        assertFalse(vm.state.value.showEmailFlow)

        vm.showEmailFlow()
        assertTrue(vm.state.value.showEmailFlow)

        vm.showGoogleFlow()
        assertFalse(vm.state.value.showEmailFlow)
        assertEquals(SignInStep.EMAIL, vm.state.value.step)
    }

    @Test
    fun `release builds do not offer the email fallback`() = runTest {
        assertFalse(vm(debug = false).state.value.emailFallbackAllowed)
        assertTrue(vm(debug = true).state.value.emailFallbackAllowed)
    }

    @Test
    fun `google error messages are short and distinct`() {
        val messages = listOf(SignInError.GOOGLE_NO_ACCOUNT, SignInError.GOOGLE_FAILED, SignInError.GOOGLE_NOT_CONFIGURED)
            .map { it.message() }
        assertEquals(messages.size, messages.toSet().size)
        assertTrue(messages.all { it.isNotBlank() })
    }
}
