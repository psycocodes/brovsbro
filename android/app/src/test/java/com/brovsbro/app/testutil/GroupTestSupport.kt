package com.brovsbro.app.testutil

import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Signed-in auth double: no latency, no persistence. */
class StubAuthRepository(
    user: User = User("u-test", "me@example.com", "tester", streakDays = 7, totalPoints = 100),
) : AuthRepository {
    override val session: StateFlow<Session?> = MutableStateFlow(Session("token", user))
    override val sessionRestored: StateFlow<Boolean> = MutableStateFlow(true)
    override suspend fun startSignIn(email: String) = Unit
    override suspend fun verify(email: String, code: String) = Unit
    override suspend fun signInWithGoogle(idToken: String) = Unit
    override suspend fun signOut() = Unit
    override suspend fun me(): User = session.value?.user ?: throw AuthException.NotSignedIn()
    override suspend fun updateDisplayName(name: String): User = me()
}

suspend fun ResultRepository.finish(gameId: String) =
    submit(CapturedResult(gameId, "share text", CaptureSource.MANUAL, capturedAtMillis = 0))
