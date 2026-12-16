package com.brovsbro.app.data.repository

import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import kotlinx.coroutines.flow.StateFlow

/**
 * Email OTP auth (docs/handouts/backend.md). All suspend functions throw
 * [com.brovsbro.app.data.model.AuthException] subtypes on expected failures.
 */
interface AuthRepository {
    /** Current session, or null when signed out (or not yet [sessionRestored]). */
    val session: StateFlow<Session?>

    /** False until the persisted session has been read; UI holds a blank state until then. */
    val sessionRestored: StateFlow<Boolean>

    /** `POST /auth/start`: sends a code to [email]. */
    suspend fun startSignIn(email: String)

    /** `POST /auth/verify`: on success the session is persisted and emitted on [session]. */
    suspend fun verify(email: String, code: String)

    /**
     * `POST /auth/google {idToken}`: exchanges a Google id token for a session, like [verify]. Throws
     * [com.brovsbro.app.data.model.AuthException.InvalidGoogleToken] / `GoogleNotConfigured` / `Network`.
     */
    suspend fun signInWithGoogle(idToken: String)

    /** Clears the persisted session. Always succeeds locally, even offline. */
    suspend fun signOut()

    /** `GET /me`: refreshes the user (also updates [session]). */
    suspend fun me(): User

    /** `PATCH /me {displayName}`: returns the updated user (also updates [session]). */
    suspend fun updateDisplayName(name: String): User
}
