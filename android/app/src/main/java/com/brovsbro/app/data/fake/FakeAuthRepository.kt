package com.brovsbro.app.data.fake

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.CODE_LENGTH
import com.brovsbro.app.data.model.MAX_DISPLAY_NAME_LENGTH
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.model.isPlausibleEmail
import com.brovsbro.app.data.model.normalizeEmail
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.session.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Accepts any 6-digit code, rejects everything else with [AuthException.InvalidCode], and
 * simulates [latencyMillis] of network delay. The [store] persists the session.
 *
 * [scope] must outlive the repository (it collects the store); use an application scope.
 */
class FakeAuthRepository(
    private val store: SessionStore,
    scope: CoroutineScope,
    private val latencyMillis: Long = 400,
) : AuthRepository {

    private val _session = MutableStateFlow<Session?>(null)
    override val session: StateFlow<Session?> = _session.asStateFlow()

    private val _sessionRestored = MutableStateFlow(false)
    override val sessionRestored: StateFlow<Boolean> = _sessionRestored.asStateFlow()

    init {
        scope.launch {
            store.session.collect {
                _session.value = it
                _sessionRestored.value = true
            }
        }
    }

    override suspend fun startSignIn(email: String) {
        delay(latencyMillis)
        if (!isPlausibleEmail(email)) throw AuthException.InvalidEmail()
    }

    override suspend fun verify(email: String, code: String) {
        delay(latencyMillis)
        if (!isPlausibleEmail(email)) throw AuthException.InvalidEmail()
        if (code.length != CODE_LENGTH || !code.all { it in '0'..'9' }) throw AuthException.InvalidCode()
        signInAs(normalizeEmail(email), displayName = null)
    }

    /**
     * Takes email and name from the id token's payload **without verifying it** (see
     * [parseUnverifiedGoogleIdToken]); acceptable only because this fake has no server to ask.
     */
    override suspend fun signInWithGoogle(idToken: String) {
        delay(latencyMillis)
        val claims = parseUnverifiedGoogleIdToken(idToken)
        if (claims == null || !isPlausibleEmail(claims.email)) throw AuthException.InvalidGoogleToken()
        signInAs(normalizeEmail(claims.email), claims.name)
    }

    private suspend fun signInAs(normalizedEmail: String, displayName: String?) {
        val session = Session(
            token = "fake-token-${normalizedEmail.hashCode()}",
            user = User(
                id = "u-${normalizedEmail.hashCode()}",
                email = normalizedEmail,
                displayName = (displayName ?: normalizedEmail.substringBefore('@')).take(MAX_DISPLAY_NAME_LENGTH),
                streakDays = 3,
                totalPoints = 120,
            ),
        )
        store.save(session)
        _session.value = session
    }

    override suspend fun signOut() {
        store.clear()
        _session.value = null
    }

    override suspend fun me(): User {
        delay(latencyMillis)
        return _session.value?.user ?: throw AuthException.NotSignedIn()
    }

    override suspend fun updateDisplayName(name: String): User {
        delay(latencyMillis)
        val current = _session.value ?: throw AuthException.NotSignedIn()
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_DISPLAY_NAME_LENGTH) throw AuthException.InvalidDisplayName()
        val updated = current.copy(user = current.user.copy(displayName = trimmed))
        store.save(updated)
        _session.value = updated
        return updated.user
    }
}
