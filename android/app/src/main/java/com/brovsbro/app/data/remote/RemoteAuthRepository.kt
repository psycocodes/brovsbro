package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.CODE_LENGTH
import com.brovsbro.app.data.model.MAX_DISPLAY_NAME_LENGTH
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.model.isPlausibleEmail
import com.brovsbro.app.data.model.normalizeEmail
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.session.SessionStore
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Email OTP auth against the real backend. The [store] persists the session; [session] is what the
 * [AuthInterceptor] reads the bearer token from.
 *
 * [scope] must outlive the repository (it collects the store); use an application scope.
 */
class RemoteAuthRepository(
    private val api: BroVsBroApi,
    private val store: SessionStore,
    private val scope: CoroutineScope,
    private val timezoneId: () -> String = { ZoneId.systemDefault().id },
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
        if (!isPlausibleEmail(email)) throw AuthException.InvalidEmail()
        call(AuthOp.START) { api.startLogin(StartLoginRequest(normalizeEmail(email))) }
    }

    override suspend fun verify(email: String, code: String) {
        if (!isPlausibleEmail(email)) throw AuthException.InvalidEmail()
        if (code.length != CODE_LENGTH || !code.all { it in '0'..'9' }) throw AuthException.InvalidCode()
        completeSignIn(call(AuthOp.VERIFY) { api.verifyLogin(VerifyLoginRequest(normalizeEmail(email), code)) }.toDomain())
    }

    override suspend fun signInWithGoogle(idToken: String) {
        if (idToken.isBlank()) throw AuthException.InvalidGoogleToken()
        completeSignIn(call(AuthOp.GOOGLE) { api.googleLogin(GoogleLoginRequest(idToken)) }.toDomain())
    }

    /** What every successful login does: persist, publish, and tell the server the device time zone. */
    private suspend fun completeSignIn(session: Session) {
        store.save(session)
        _session.value = session
        syncTimezone()
    }

    override suspend fun signOut() {
        val token = _session.value?.token
        store.clear()
        _session.value = null
        // Best effort: revoking server-side must not hold up (or fail) a local sign-out.
        if (token != null) {
            scope.launch { runCatching { apiCall { api.logout("Bearer $token") } } }
        }
    }

    override suspend fun me(): User {
        val current = _session.value ?: throw AuthException.NotSignedIn()
        val user = call(AuthOp.ME) { api.getMe() }.toDomain()
        return saveUser(current, user)
    }

    override suspend fun updateDisplayName(name: String): User {
        val current = _session.value ?: throw AuthException.NotSignedIn()
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_DISPLAY_NAME_LENGTH) throw AuthException.InvalidDisplayName()
        val user = call(AuthOp.UPDATE_NAME) { api.updateMe(UpdateMeRequest(displayName = trimmed)) }.toDomain()
        return saveUser(current, user)
    }

    /** `PATCH /me {timezone}` with the device zone. Best effort; the server also learns it from results. */
    suspend fun syncTimezone() {
        try {
            apiCall { api.updateMe(UpdateMeRequest(timezone = timezoneId())) }
        } catch (_: ApiException) {
        }
    }

    /**
     * Called (via the interceptor) when the server rejected [token] with 401: the session is over.
     * Ignored if the user has signed in again since, so a late 401 cannot sign out the new session.
     */
    fun onTokenRejected(token: String) {
        scope.launch {
            if (_session.value?.token == token) {
                store.clear()
                _session.value = null
            }
        }
    }

    private suspend fun saveUser(current: Session, user: User): User {
        // The session may have changed (sign-out) while the request was in flight.
        if (_session.value?.token == current.token) {
            val updated = current.copy(user = user)
            store.save(updated)
            _session.value = updated
        }
        return user
    }

    private suspend fun <T> call(op: AuthOp, block: suspend () -> T): T = try {
        apiCall(block)
    } catch (e: ApiException) {
        throw e.toAuthException(op)
    }
}
