package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.testutil.InMemorySessionStore
import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteAuthRepositoryTest {
    private var auth: RemoteAuthRepository? = null
    private val rig = ApiTestRig(tokenSource = { auth?.session?.value?.token })
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() {
        scope.cancel()
        rig.close()
    }

    private fun repo(store: InMemorySessionStore = InMemorySessionStore()) =
        RemoteAuthRepository(rig.api, store, scope, timezoneId = { "Asia/Kolkata" }).also { auth = it }

    private val signedIn = Session("bvb_old", User("u1", "a@b.co", "aarav", 1, 5))

    @Test
    fun `sign-in posts the normalised email, stores the session and sends the time zone`() = runBlocking {
        val store = InMemorySessionStore()
        val auth = repo(store)
        rig.noContent()
        rig.json("""{"token":"bvb_abc","user":${Fixtures.user}}""")
        rig.json(Fixtures.user)

        auth.startSignIn("  A@B.co ")
        auth.verify("A@B.co", "042137")

        assertEquals("""{"email":"a@b.co"}""", rig.request().body!!.utf8())
        val verify = rig.request()
        assertEquals("/auth/verify", verify.url.encodedPath)
        assertEquals("""{"email":"a@b.co","code":"042137"}""", verify.body!!.utf8())
        // No token on login calls; the PATCH /me that follows carries the new one.
        assertNull(verify.headers["Authorization"])
        val patch = rig.request()
        assertEquals("PATCH", patch.method)
        assertEquals("""{"timezone":"Asia/Kolkata"}""", patch.body!!.utf8())
        assertEquals("Bearer bvb_abc", patch.headers["Authorization"])

        assertEquals("bvb_abc", auth.session.value?.token)
        assertEquals("bvb_abc", store.session.first()?.token)
    }

    @Test
    fun `a failed time zone sync does not fail sign-in`() = runBlocking {
        val auth = repo()
        rig.json("""{"token":"bvb_abc","user":${Fixtures.user}}""")
        rig.apiError(500, "INTERNAL")
        auth.verify("a@b.co", "123456")
        assertNotNull(auth.session.value)
    }

    @Test
    fun `wrong code and local validation`() = runBlocking {
        val auth = repo()
        rig.apiError(401, "INVALID_CODE")
        expectThrows<AuthException.InvalidCode> { auth.verify("a@b.co", "000000") }
        expectThrows<AuthException.InvalidEmail> { auth.startSignIn("nope") }
        expectThrows<AuthException.InvalidCode> { auth.verify("a@b.co", "12") }
        assertEquals(1, rig.server.requestCount)
        rig.apiError(429, "RATE_LIMITED", "x", "Retry-After" to "60")
        val limited = expectThrows<AuthException.RateLimited> { auth.startSignIn("a@b.co") }
        assertEquals(60, limited.retryAfterSeconds)
    }

    @Test
    fun `google sign-in posts the id token without a bearer, stores the session and sends the time zone`() = runBlocking {
        val store = InMemorySessionStore(signedIn) // a stale token must not be sent on this call
        val auth = repo(store)
        withTimeout(5_000) { auth.session.first { it != null } }
        rig.json("""{"token":"bvb_google","user":${Fixtures.user}}""")
        rig.json(Fixtures.user)

        auth.signInWithGoogle("eyJ.id.token")

        val login = rig.request()
        assertEquals("POST", login.method)
        assertEquals("/auth/google", login.url.encodedPath)
        assertEquals("""{"idToken":"eyJ.id.token"}""", login.body!!.utf8())
        assertNull(login.headers["Authorization"])
        assertNull(login.headers[NO_AUTH_HEADER])
        val patch = rig.request()
        assertEquals("PATCH", patch.method)
        assertEquals("""{"timezone":"Asia/Kolkata"}""", patch.body!!.utf8())
        assertEquals("Bearer bvb_google", patch.headers["Authorization"])

        assertEquals("bvb_google", auth.session.value?.token)
        assertEquals("bvb_google", store.session.first()?.token)
    }

    @Test
    fun `google sign-in errors map to typed exceptions and do not sign out`() = runBlocking {
        val store = InMemorySessionStore(signedIn)
        val auth = repo(store)
        withTimeout(5_000) { auth.session.first { it != null } }

        rig.apiError(401, "INVALID_GOOGLE_TOKEN")
        expectThrows<AuthException.InvalidGoogleToken> { auth.signInWithGoogle("x.y.z") }
        rig.apiError(503, "GOOGLE_NOT_CONFIGURED")
        expectThrows<AuthException.GoogleNotConfigured> { auth.signInWithGoogle("x.y.z") }
        rig.apiError(429, "RATE_LIMITED", "x", "Retry-After" to "60")
        expectThrows<AuthException.RateLimited> { auth.signInWithGoogle("x.y.z") }
        rig.apiError(500, "INTERNAL")
        expectThrows<AuthException.Network> { auth.signInWithGoogle("x.y.z") }

        // A 401 on a login call must never clear the (old) session through the interceptor.
        Thread.sleep(100)
        assertNotNull(auth.session.value)
        assertEquals("bvb_old", store.session.first()?.token)
    }

    @Test
    fun `google sign-in with a blank token or no network`() = runBlocking {
        val auth = repo()
        expectThrows<AuthException.InvalidGoogleToken> { auth.signInWithGoogle("  ") }
        assertEquals(0, rig.server.requestCount)
        rig.server.close()
        expectThrows<AuthException.Network> { auth.signInWithGoogle("x.y.z") }
        Unit
    }

    @Test
    fun `a failed time zone sync does not fail google sign-in`() = runBlocking {
        val auth = repo()
        rig.json("""{"token":"bvb_g","user":${Fixtures.user}}""")
        rig.apiError(500, "INTERNAL")
        auth.signInWithGoogle("x.y.z")
        assertEquals("bvb_g", auth.session.value?.token)
    }
    @Test
    fun `network failure while signing in`() = runBlocking {
        val auth = repo()
        rig.server.close()
        expectThrows<AuthException.Network> { auth.startSignIn("a@b.co") }
        Unit
    }

    @Test
    fun `a rejected token signs out, a stale one does not`() = runBlocking {
        val store = InMemorySessionStore(signedIn)
        val auth = repo(store)
        withTimeout(5_000) { auth.sessionRestored.first { it } }

        auth.onTokenRejected("some-older-token")
        Thread.sleep(100)
        assertNotNull(auth.session.value)

        auth.onTokenRejected("bvb_old")
        withTimeout(5_000) { auth.session.first { it == null } }
        assertNull(store.session.first())
    }

    @Test
    fun `sign-out clears locally then revokes the token on the server`() = runBlocking {
        val auth = repo(InMemorySessionStore(signedIn))
        withTimeout(5_000) { auth.session.first { it != null } }
        rig.noContent()

        auth.signOut()

        assertNull(auth.session.value)
        val logout = rig.request()
        assertEquals("/auth/logout", logout.url.encodedPath)
        assertEquals("Bearer bvb_old", logout.headers["Authorization"])
    }

    @Test
    fun `me and display name refresh the stored user`() = runBlocking {
        val store = InMemorySessionStore(signedIn)
        val auth = repo(store)
        withTimeout(5_000) { auth.session.first { it != null } }

        rig.json(Fixtures.user.replace("aarav", "meera"))
        assertEquals("meera", auth.me().displayName)
        assertEquals("meera", store.session.first()?.user?.displayName)
        assertEquals("bvb_old", store.session.first()?.token)

        rig.json(Fixtures.user.replace("aarav", "neha"))
        assertEquals("neha", auth.updateDisplayName(" neha ").displayName)
        rig.request()
        assertEquals("""{"displayName":"neha"}""", rig.request().body!!.utf8())

        rig.apiError(401, "UNAUTHORIZED")
        expectThrows<AuthException.NotSignedIn> { auth.me() }
        Unit
    }

    @Test
    fun `me without a session`() = runBlocking {
        expectThrows<AuthException.NotSignedIn> { repo().me() }
        Unit
    }
}
