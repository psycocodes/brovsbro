package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.GroupException
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.ResultException
import com.brovsbro.app.testutil.expectThrows
import java.io.IOException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorMappingTest {
    private val rig = ApiTestRig()

    @After
    fun tearDown() = rig.close()

    private fun http(status: Int, code: String?, retryAfter: Int? = null) =
        ApiException.Http(status, code, "m", retryAfter)

    // ---- apiCall: envelope parsing ----------------------------------------------------------

    @Test
    fun `error envelope and Retry-After are parsed`() = runBlocking {
        rig.apiError(429, "RATE_LIMITED", "slow down", "Retry-After" to "7")
        val e = expectThrows<ApiException.Http> { apiCall { rig.api.getMe() } }
        assertEquals(429, e.status)
        assertEquals("RATE_LIMITED", e.code)
        assertEquals(7, e.retryAfterSeconds)
    }

    @Test
    fun `a non-envelope error body still becomes an Http failure`() = runBlocking {
        rig.server.enqueue(MockResponse.Builder().code(502).body("<html>Bad gateway</html>").build())
        val e = expectThrows<ApiException.Http> { apiCall { rig.api.getMe() } }
        assertEquals(502, e.status)
        assertNull(e.code)
        assertNull(e.retryAfterSeconds)
    }

    @Test
    fun `an unreachable server is an Io failure`() = runBlocking {
        rig.server.close()
        expectThrows<ApiException.Io> { apiCall { rig.api.getMe() } }
        Unit
    }

    @Test
    fun `a 200 body that breaks the contract is an Io failure`() = runBlocking {
        rig.json("""{"nope":true}""")
        expectThrows<ApiException.Io> { apiCall { rig.api.getMe() } }
        Unit
    }

    @Test
    fun `non-IO exceptions pass through`() = runBlocking {
        expectThrows<IllegalStateException> { apiCall { throw IllegalStateException("boom") } }
        Unit
    }

    // ---- auth --------------------------------------------------------------------------------

    @Test
    fun `auth errors`() {
        assertTrue(http(401, "INVALID_CODE").toAuthException(AuthOp.VERIFY) is AuthException.InvalidCode)
        assertTrue(http(401, "UNAUTHORIZED").toAuthException(AuthOp.ME) is AuthException.NotSignedIn)
        assertTrue(http(400, "VALIDATION_ERROR").toAuthException(AuthOp.START) is AuthException.InvalidEmail)
        assertTrue(http(400, "VALIDATION_ERROR").toAuthException(AuthOp.VERIFY) is AuthException.InvalidCode)
        assertTrue(http(400, "VALIDATION_ERROR").toAuthException(AuthOp.UPDATE_NAME) is AuthException.InvalidDisplayName)
        assertTrue(http(500, "INTERNAL").toAuthException(AuthOp.ME) is AuthException.Network)
        assertTrue(ApiException.Io(IOException()).toAuthException(AuthOp.START) is AuthException.Network)
        val limited = http(429, "RATE_LIMITED", retryAfter = 30).toAuthException(AuthOp.START)
        assertEquals(30, (limited as AuthException.RateLimited).retryAfterSeconds)
    }

    // ---- groups ------------------------------------------------------------------------------

    @Test
    fun `group errors`() {
        assertTrue(http(404, "NOT_FOUND").toGroupException(GroupOp.JOIN) is GroupException.InvalidInviteCode)
        assertTrue(http(404, "NOT_FOUND").toGroupException(GroupOp.DETAIL) is GroupException.NotFound)
        assertTrue(http(403, "FORBIDDEN").toGroupException(GroupOp.UPDATE) is GroupException.NotCreator)
        assertTrue(http(400, "VALIDATION_ERROR").toGroupException(GroupOp.CREATE) is GroupException.InvalidName)
        assertTrue(http(400, "VALIDATION_ERROR").toGroupException(GroupOp.JOIN) is GroupException.InvalidInviteCode)
        assertTrue(http(503, null).toGroupException(GroupOp.LIST) is GroupException.Network)
        assertTrue(ApiException.Io(IOException()).toGroupException(GroupOp.LIST) is GroupException.Network)
    }

    // ---- chat --------------------------------------------------------------------------------

    @Test
    fun `chat errors`() {
        assertTrue(http(403, "CHAT_LOCKED").toChatException() is ChatException.Locked)
        assertTrue(http(403, "FORBIDDEN").toChatException() is ChatException.NotMember)
        assertTrue(http(404, "NOT_FOUND").toChatException() is ChatException.NotFound)
        assertTrue(http(400, "VALIDATION_ERROR").toChatException() is ChatException.InvalidMessage)
        assertTrue(http(500, "INTERNAL").toChatException() is ChatException.Network)
        assertTrue(ApiException.Io(IOException()).toChatException() is ChatException.Network)
        val limited = http(429, "RATE_LIMITED", retryAfter = 4).toChatException()
        assertEquals(4, (limited as ChatException.RateLimited).retryAfterSeconds)
    }

    @Test
    fun `websocket error codes map like REST ones`() {
        assertTrue(chatExceptionFor(null, "CHAT_LOCKED") is ChatException.Locked)
        assertTrue(chatExceptionFor(null, "FORBIDDEN") is ChatException.NotMember)
        assertTrue(chatExceptionFor(null, "NOT_FOUND") is ChatException.NotFound)
        assertTrue(chatExceptionFor(null, "INTERNAL") is ChatException.Network)
    }

    // ---- leaderboards and results ------------------------------------------------------------

    @Test
    fun `leaderboard and result errors`() {
        assertTrue(http(404, "NOT_FOUND").toLeaderboardException() is LeaderboardException.NotFound)
        assertTrue(http(500, null).toLeaderboardException() is LeaderboardException.Network)
        assertTrue(ApiException.Io(IOException()).toLeaderboardException() is LeaderboardException.Network)
        assertTrue(http(400, "VALIDATION_ERROR").toResultException() is ResultException.Invalid)
        assertTrue(http(401, "UNAUTHORIZED").toResultException() is ResultException.NotSignedIn)
        assertTrue(http(500, null).toResultException() is ResultException.Network)
        assertTrue(ApiException.Io(IOException()).toResultException() is ResultException.Network)
    }
}
