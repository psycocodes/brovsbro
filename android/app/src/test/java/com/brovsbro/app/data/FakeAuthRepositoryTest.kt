@file:OptIn(ExperimentalCoroutinesApi::class)

package com.brovsbro.app.data

import com.brovsbro.app.data.fake.FakeAuthRepository
import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.session.SessionStore
import com.brovsbro.app.testutil.InMemorySessionStore
import com.brovsbro.app.testutil.MainDispatcherRule
import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FakeAuthRepositoryTest {
    @get:Rule val main = MainDispatcherRule()

    private fun TestScope.repo(store: InMemorySessionStore = InMemorySessionStore()) =
        FakeAuthRepository(store, backgroundScope, latencyMillis = 100)

    @Test
    fun `session is not restored until the store has been read`() = runTest {
        val slowStore = object : SessionStore {
            override val session: Flow<Session?> = flow {
                delay(50)
                emit(null)
            }
            override suspend fun save(session: Session) = Unit
            override suspend fun clear() = Unit
        }
        val repo = FakeAuthRepository(slowStore, backgroundScope, latencyMillis = 100)
        runCurrent()
        assertFalse(repo.sessionRestored.value)
        advanceTimeBy(50)
        runCurrent()
        assertTrue(repo.sessionRestored.value)
    }

    @Test
    fun `restores nothing when store is empty`() = runTest {
        val repo = repo()
        runCurrent()
        assertTrue(repo.sessionRestored.value)
        assertNull(repo.session.value)
    }

    @Test
    fun `restores a persisted session`() = runTest {
        val store = InMemorySessionStore()
        val first = repo(store)
        first.verify("a@b.co", "123456")
        runCurrent()

        val second = repo(store)
        runCurrent()
        assertTrue(second.sessionRestored.value)
        assertEquals("a@b.co", second.session.value?.user?.email)
    }

    @Test
    fun `any 6 digit code signs in and normalizes email`() = runTest {
        val repo = repo()
        repo.startSignIn("  Kai@Example.COM ")
        repo.verify("  Kai@Example.COM ", "000000")
        val session = repo.session.value
        assertNotNull(session)
        assertEquals("kai@example.com", session!!.user.email)
    }

    @Test
    fun `bad codes are rejected with InvalidCode and leave no session`() = runTest {
        val repo = repo()
        for (code in listOf("", "12345", "1234567", "12345a", "abcdef", "12 456")) {
            expectThrows<AuthException.InvalidCode> { repo.verify("a@b.co", code) }
        }
        assertNull(repo.session.value)
    }

    @Test
    fun `bad email is rejected on start and verify`() = runTest {
        val repo = repo()
        expectThrows<AuthException.InvalidEmail> { repo.startSignIn("nope") }
        expectThrows<AuthException.InvalidEmail> { repo.verify("nope", "123456") }
    }

    @Test
    fun `calls simulate latency`() = runTest {
        val repo = repo()
        val before = currentTime
        repo.startSignIn("a@b.co")
        assertEquals(100L, currentTime - before)
    }

    @Test
    fun `sign out clears session and store`() = runTest {
        val store = InMemorySessionStore()
        val repo = repo(store)
        repo.verify("a@b.co", "123456")
        repo.signOut()
        runCurrent()
        assertNull(repo.session.value)
        assertNull(repo(store).also { runCurrent() }.session.value)
    }

    @Test
    fun `update display name persists and trims`() = runTest {
        val store = InMemorySessionStore()
        val repo = repo(store)
        repo.verify("a@b.co", "123456")
        val updated = repo.updateDisplayName("  Kai  ")
        assertEquals("Kai", updated.displayName)
        assertEquals("Kai", repo.me().displayName)
        assertEquals("Kai", repo.session.value?.user?.displayName)
        runCurrent()
        assertEquals("Kai", repo(store).also { runCurrent() }.session.value?.user?.displayName)
    }

    @Test
    fun `invalid display names are rejected`() = runTest {
        val repo = repo()
        repo.verify("a@b.co", "123456")
        expectThrows<AuthException.InvalidDisplayName> { repo.updateDisplayName("   ") }
        expectThrows<AuthException.InvalidDisplayName> { repo.updateDisplayName("x".repeat(31)) }
    }

    @Test
    fun `me and update require a session`() = runTest {
        val repo = repo()
        expectThrows<AuthException.NotSignedIn> { repo.me() }
        expectThrows<AuthException.NotSignedIn> { repo.updateDisplayName("Kai") }
    }
}
