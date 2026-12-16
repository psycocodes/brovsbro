package com.brovsbro.app.data.fake

import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** The two claims the fake needs from a Google id token. [name] may be null (Google omits it for some accounts). */
data class FakeGoogleClaims(val email: String, val name: String?)

/**
 * Reads `email` and `name` from the payload of a Google id token (a JWT: `header.payload.signature`,
 * each part base64url). **The signature is NOT checked and the token is trusted blindly.** This exists
 * only so [FakeAuthRepository] can sign in with a real Google account when no backend is configured;
 * the real repository sends the token to the server, which verifies it. Never use this for anything
 * that decides who someone is.
 *
 * Returns null when the token is not a JWT with a payload containing an `email`.
 */
fun parseUnverifiedGoogleIdToken(idToken: String): FakeGoogleClaims? = try {
    val parts = idToken.trim().split('.')
    val payload = if (parts.size >= 2) {
        Json.parseToJsonElement(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)).jsonObject
    } else {
        null
    }
    val email = payload?.string("email")?.trim()?.takeIf { it.isNotEmpty() }
    if (payload == null || email == null) null else FakeGoogleClaims(email, payload.string("name")?.trim()?.takeIf { it.isNotEmpty() })
} catch (_: IllegalArgumentException) {
    null // not valid base64url
} catch (_: SerializationException) {
    null // not JSON, or the payload is not an object
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
