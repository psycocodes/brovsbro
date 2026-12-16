@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.feature.auth

import com.brovsbro.app.data.fake.FakeAuthRepository
import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.testutil.InMemorySessionStore
import com.brovsbro.app.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SignInViewModelTest {
    @get:Rule val main = MainDispatcherRule()

    private fun TestScope.fakeAuth() =
        FakeAuthRepository(InMemorySessionStore(), backgroundScope, latencyMillis = 100)

    private fun TestScope.vm(
        auth: AuthRepository = fakeAuth(),
        cooldown: Int = 30,
    ) = SignInViewModel(auth, resendCooldownSeconds = cooldown)

    @Test
    fun `starts on email step with continue disabled`() = runTest {
        val vm = vm()
        val s = vm.state.value
        assertEquals(SignInStep.EMAIL, s.step)
        assertFalse(s.canSubmitEmail)
    }

    @Test
    fun `email validation gates submit`() = runTest {
        val vm = vm()
        for (bad in listOf("", "a", "a@b", "a@b.", "@b.co", "a b@c.co")) {
            vm.onEmailChange(bad)
            assertFalse(bad, vm.state.value.canSubmitEmail)
        }
        vm.onEmailChange("a@b.co")
        assertTrue(vm.state.value.canSubmitEmail)
    }

    @Test
    fun `submitting email shows loading then moves to code step with cooldown`() = runTest {
        val vm = vm()
        vm.onEmailChange("Kai@Example.com")
        vm.submitEmail()
        assertTrue(vm.state.value.isLoading)
        assertEquals(SignInStep.EMAIL, vm.state.value.step)

        advanceTimeBy(100)
        runCurrent()
        val s = vm.state.value
        assertFalse(s.isLoading)
        assertEquals(SignInStep.CODE, s.step)
        assertEquals("kai@example.com", s.email)
        assertEquals(30, s.resendSecondsLeft)
        assertNull(s.error)
    }

    @Test
    fun `correct code signs in`() = runTest {
        val auth = fakeAuth()
        val vm = vm(auth)
        goToCodeStep(vm)

        vm.onCodeChange("123456") // 6th digit auto-submits
        assertTrue(vm.state.value.isLoading)
        advanceUntilIdle()

        assertNotNull(auth.session.value)
        assertFalse(vm.state.value.isLoading)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `code input keeps digits only and caps at six`() = runTest {
        val vm = vm()
        goToCodeStep(vm)
        vm.onCodeChange("12a-3 4")
        assertEquals("1234", vm.state.value.code)
        vm.onCodeChange("12345678")
        assertEquals("123456", vm.state.value.code)
    }

    @Test
    fun `rejected code shows error and clears the field`() = runTest {
        val auth = RejectingCodeAuth()
        val vm = vm(auth)
        goToCodeStep(vm)

        vm.onCodeChange("123456")
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(SignInError.INVALID_CODE, s.error)
        assertEquals("", s.code)
        assertFalse(s.isLoading)
        assertEquals(SignInStep.CODE, s.step)

        vm.onCodeChange("1") // typing again clears the error
        assertNull(vm.state.value.error)
    }

    @Test
    fun `network failure on start keeps the email step and surfaces the error`() = runTest {
        val vm = vm(RejectingCodeAuth(startFails = true))
        vm.onEmailChange("a@b.co")
        vm.submitEmail()
        advanceUntilIdle()

        assertEquals(SignInStep.EMAIL, vm.state.value.step)
        assertEquals(SignInError.NETWORK, vm.state.value.error)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun `rate limit on start surfaces the wait and clears when typing`() = runTest {
        val vm = vm(RejectingCodeAuth(startFails = true, startFailure = AuthException.RateLimited(600)))
        vm.onEmailChange("a@b.co")
        vm.submitEmail()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(SignInStep.EMAIL, s.step)
        assertEquals(SignInError.RATE_LIMITED, s.error)
        assertEquals(600, s.retryAfterSeconds)

        vm.onEmailChange("a@b.com")
        assertNull(vm.state.value.error)
        assertNull(vm.state.value.retryAfterSeconds)
    }

    @Test
    fun `rate limit message rounds the wait up to minutes`() {
        assertEquals("Too many codes requested. Try again in 10 min", SignInError.RATE_LIMITED.message(600))
        assertEquals("Too many codes requested. Try again in 1 min", SignInError.RATE_LIMITED.message(30))
        assertEquals("Too many codes requested. Try again in 2 min", SignInError.RATE_LIMITED.message(61))
        assertEquals("Too many codes requested. Try again in a few minutes.", SignInError.RATE_LIMITED.message(null))
    }

    @Test
    fun `resend is blocked during cooldown and allowed after`() = runTest {
        val vm = vm(cooldown = 3)
        goToCodeStep(vm)
        assertFalse(vm.state.value.canResend)
        vm.resend() // ignored
        assertFalse(vm.state.value.isLoading)

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, vm.state.value.resendSecondsLeft)
        assertFalse(vm.state.value.canResend)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(0, vm.state.value.resendSecondsLeft)
        assertTrue(vm.state.value.canResend)

        vm.resend()
        assertTrue(vm.state.value.isLoading)
        advanceTimeBy(100)
        runCurrent()
        assertEquals(3, vm.state.value.resendSecondsLeft) // cooldown restarts
        advanceUntilIdle()
    }

    @Test
    fun `change email returns to the email step and keeps the address`() = runTest {
        val vm = vm()
        goToCodeStep(vm)
        vm.changeEmail()
        val s = vm.state.value
        assertEquals(SignInStep.EMAIL, s.step)
        assertEquals("a@b.co", s.email)
        assertEquals("", s.code)
        assertEquals(0, s.resendSecondsLeft)
        advanceUntilIdle() // cooldown job must be cancelled; nothing should resurrect the countdown
        assertEquals(0, vm.state.value.resendSecondsLeft)
    }

    private fun TestScope.goToCodeStep(vm: SignInViewModel) {
        vm.onEmailChange("a@b.co")
        vm.submitEmail()
        advanceTimeBy(100)
        runCurrent()
        assertEquals(SignInStep.CODE, vm.state.value.step)
    }

    /** Auth double with scripted failures; no latency. */
    private class RejectingCodeAuth(
        private val startFails: Boolean = false,
        private val startFailure: AuthException = AuthException.Network(),
    ) : AuthRepository {
        override val session: StateFlow<Session?> = MutableStateFlow(null)
        override val sessionRestored: StateFlow<Boolean> = MutableStateFlow(true)
        override suspend fun startSignIn(email: String) {
            if (startFails) throw startFailure
        }
        override suspend fun verify(email: String, code: String) = throw AuthException.InvalidCode()
        override suspend fun signInWithGoogle(idToken: String) = throw AuthException.InvalidGoogleToken()
        override suspend fun signOut() = Unit
        override suspend fun me(): User = throw AuthException.NotSignedIn()
        override suspend fun updateDisplayName(name: String): User = throw AuthException.NotSignedIn()
    }
}
