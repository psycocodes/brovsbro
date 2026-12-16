package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.testutil.InMemorySessionStore
import com.brovsbro.app.testutil.expectThrows
import java.util.Base64
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FakeGoogleTokenTest {
    /** An unsigned JWT-shaped string; the fake never checks the signature. */
    private fun token(payloadJson: String): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        return enc.encodeToString("""{"alg":"RS256"}""".toByteArray()) + "." +
            enc.encodeToString(payloadJson.toByteArray()) + ".sig"
    }

    @Test
    fun `reads email and name from the payload`() {
        val claims = parseUnverifiedGoogleIdToken(token("""{"email":"Kai@Example.com","name":"Kai Lee","sub":"1"}"""))
        assertEquals(FakeGoogleClaims("Kai@Example.com", "Kai Lee"), claims)
    }

    @Test
    fun `non-ascii names survive and a missing name is null`() {
        assertEquals("Zoë 🙂", parseUnverifiedGoogleIdToken(token("""{"email":"a@b.co","name":"Zoë 🙂"}"""))!!.name)
        assertNull(parseUnverifiedGoogleIdToken(token("""{"email":"a@b.co"}"""))!!.name)
        assertNull(parseUnverifiedGoogleIdToken(token("""{"email":"a@b.co","name":"  "}"""))!!.name)
    }

    @Test
    fun `garbage is rejected, not thrown`() {
        for (bad in listOf("", "nope", "a.b", "a.%%%.c", token("""["x"]"""), token("not json"), token("""{"name":"x"}"""), token("""{"email":"  "}"""), token("""{"email":5}"""))) {
            assertNull(bad, parseUnverifiedGoogleIdToken(bad))
        }
    }

    @Test
    fun `fake sign-in creates the session from the token`() = runTest {
        val store = InMemorySessionStore()
        val auth = FakeAuthRepository(store, backgroundScope, latencyMillis = 0)
        auth.signInWithGoogle(token("""{"email":"Kai@Example.com","name":"Kai Lee"}"""))

        val user = auth.session.value!!.user
        assertEquals("kai@example.com", user.email)
        assertEquals("Kai Lee", user.displayName)
        assertEquals("kai@example.com", store.session.first()?.user?.email)
    }

    @Test
    fun `fake sign-in falls back to the email name, caps the length, and matches the email-code user`() = runTest {
        val auth = FakeAuthRepository(InMemorySessionStore(), backgroundScope, latencyMillis = 0)
        auth.signInWithGoogle(token("""{"email":"kai@example.com"}"""))
        val viaGoogle = auth.session.value!!.user
        assertEquals("kai", viaGoogle.displayName)

        auth.verify("kai@example.com", "123456")
        assertEquals(viaGoogle.id, auth.session.value!!.user.id)

        auth.signInWithGoogle(token("""{"email":"a@b.co","name":"${"x".repeat(80)}"}"""))
        assertEquals(30, auth.session.value!!.user.displayName.length)
    }

    @Test
    fun `fake sign-in rejects a bad token`() = runTest {
        val auth = FakeAuthRepository(InMemorySessionStore(), backgroundScope, latencyMillis = 0)
        expectThrows<AuthException.InvalidGoogleToken> { auth.signInWithGoogle("garbage") }
        expectThrows<AuthException.InvalidGoogleToken> { auth.signInWithGoogle(token("""{"email":"not-an-email"}""")) }
        assertNull(auth.session.value)
    }
}
