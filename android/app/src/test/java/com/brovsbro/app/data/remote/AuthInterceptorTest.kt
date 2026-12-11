package com.brovsbro.app.data.remote

import com.brovsbro.app.testutil.expectThrows
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthInterceptorTest {
    private val rejected = mutableListOf<String>()
    private val rig = ApiTestRig(token = "tok-1", onUnauthorized = { rejected += it })

    @After
    fun tearDown() = rig.close()

    @Test
    fun `authenticated calls carry the bearer token`() = runBlocking {
        rig.json(Fixtures.user)
        apiCall { rig.api.getMe() }
        assertEquals("Bearer tok-1", rig.request().headers["Authorization"])
    }

    @Test
    fun `the token is read per request`() = runBlocking {
        rig.json(Fixtures.user)
        rig.json(Fixtures.user)
        apiCall { rig.api.getMe() }
        rig.token = "tok-2"
        apiCall { rig.api.getMe() }
        assertEquals("Bearer tok-1", rig.request().headers["Authorization"])
        assertEquals("Bearer tok-2", rig.request().headers["Authorization"])
    }

    @Test
    fun `no-auth calls carry no token and the marker header is not sent`() = runBlocking {
        rig.json("[]")
        apiCall { rig.api.listGames() }
        val request = rig.request()
        assertNull(request.headers["Authorization"])
        assertNull(request.headers[NO_AUTH_HEADER])
    }

    @Test
    fun `signed out requests go without a header`() = runBlocking {
        rig.token = null
        rig.json(Fixtures.user)
        apiCall { rig.api.getMe() }
        assertNull(rig.request().headers["Authorization"])
    }

    @Test
    fun `401 on an authenticated call reports the rejected token`() = runBlocking {
        rig.apiError(401, "UNAUTHORIZED")
        val e = expectThrows<ApiException.Http> { apiCall { rig.api.getMe() } }
        assertEquals(401, e.status)
        assertEquals(listOf("tok-1"), rejected)
    }

    @Test
    fun `401 on a login call is a wrong code, not a dead session`() = runBlocking {
        rig.apiError(401, "INVALID_CODE")
        val e = expectThrows<ApiException.Http> { apiCall { rig.api.verifyLogin(VerifyLoginRequest("a@b.co", "123456")) } }
        assertEquals("INVALID_CODE", e.code)
        assertEquals(emptyList<String>(), rejected)
    }

    @Test
    fun `an explicit Authorization header wins (logout after the local session is gone)`() = runBlocking {
        rig.token = null
        rig.noContent()
        apiCall { rig.api.logout("Bearer old-token") }
        assertEquals("Bearer old-token", rig.request().headers["Authorization"])
    }

    @Test
    fun `other errors do not touch the session`() = runBlocking {
        rig.apiError(403, "FORBIDDEN")
        expectThrows<ApiException.Http> { apiCall { rig.api.getMe() } }
        assertEquals(emptyList<String>(), rejected)
    }
}
