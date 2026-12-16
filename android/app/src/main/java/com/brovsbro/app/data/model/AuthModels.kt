package com.brovsbro.app.data.model

/** Mirrors `GET /me` (docs/handouts/backend.md). */
data class User(
    val id: String,
    val email: String,
    val displayName: String,
    val streakDays: Int,
    val totalPoints: Int,
)

/** Result of `POST /auth/verify`: bearer [token] plus the signed-in [user]. */
data class Session(
    val token: String,
    val user: User,
)

/** Typed failures the UI can map to messages. Real API repos should map HTTP errors onto these. */
sealed class AuthException(message: String) : Exception(message) {
    class InvalidEmail : AuthException("Invalid email address")
    class InvalidCode : AuthException("Invalid or expired code")
    class InvalidDisplayName : AuthException("Display name must be 1-$MAX_DISPLAY_NAME_LENGTH characters")
    class NotSignedIn : AuthException("Not signed in")
    /** 429 `RATE_LIMITED` (e.g. more than 5 login codes per 15 minutes). */
    class RateLimited(val retryAfterSeconds: Int? = null) : AuthException("Too many attempts")

    /** 401 `INVALID_GOOGLE_TOKEN`: the backend could not verify the Google id token. */
    class InvalidGoogleToken : AuthException("Google sign-in was rejected")

    /** 503 `GOOGLE_NOT_CONFIGURED`: the backend has no Google client id set. */
    class GoogleNotConfigured : AuthException("Google sign-in is not configured on the server")

    class Network : AuthException("Network error")
}

const val MAX_DISPLAY_NAME_LENGTH = 30
const val CODE_LENGTH = 6

private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

/** Deliberately loose; the backend is the real validator. */
fun isPlausibleEmail(email: String): Boolean = EMAIL_REGEX.matches(email.trim())

fun normalizeEmail(email: String): String = email.trim().lowercase()
