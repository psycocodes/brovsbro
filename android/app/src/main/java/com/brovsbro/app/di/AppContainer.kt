package com.brovsbro.app.di

import android.content.Context
import com.brovsbro.app.BuildConfig
import com.brovsbro.app.data.fake.FakeAuthRepository
import com.brovsbro.app.data.fake.FakeChatRepository
import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeLeaderboardRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.remote.ApiClient
import com.brovsbro.app.data.remote.ChatSocket
import com.brovsbro.app.data.remote.DataStorePendingResultStore
import com.brovsbro.app.data.remote.PendingResultSync
import com.brovsbro.app.data.remote.RemoteAuthRepository
import com.brovsbro.app.data.remote.RemoteChatRepository
import com.brovsbro.app.data.remote.RemoteGameRepository
import com.brovsbro.app.data.remote.RemoteGroupRepository
import com.brovsbro.app.data.remote.RemoteLeaderboardRepository
import com.brovsbro.app.data.remote.RemoteResultRepository
import com.brovsbro.app.data.remote.WorkManagerPendingResultScheduler
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.data.session.DataStoreSessionStore
import com.brovsbro.app.data.session.SessionStore
import com.brovsbro.app.feature.auth.CredentialManagerGoogleSignInClient
import com.brovsbro.app.feature.auth.GoogleSignInClient
import com.brovsbro.app.feature.groups.IncomingInviteInbox
import com.brovsbro.app.feature.submit.IncomingResultInbox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Manual dependency container. With an empty [apiBaseUrl] (the default build) every repository is an
 * in-memory fake and the app runs without a backend; with a URL (`brovsbro.apiBaseUrl`, see
 * android/README.md) they all talk to the real API. The choice is all-or-nothing: the fakes share
 * state with each other (groups, chat locks), so mixing them with real data would not make sense.
 */
class AppContainer(
    private val context: Context,
    apiBaseUrl: String = BuildConfig.API_BASE_URL,
    private val googleWebClientId: String = BuildConfig.GOOGLE_WEB_CLIENT_ID,
) {
    /** Lives as long as the process; for repositories that need to outlive a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val sessionStore: SessionStore = DataStoreSessionStore(context)

    val authRepository: AuthRepository
    val gameRepository: GameRepository
    val resultRepository: ResultRepository
    val groupRepository: GroupRepository
    val leaderboardRepository: LeaderboardRepository
    val chatRepository: ChatRepository

    /** Sends results queued while offline; null when running on fakes. */
    val pendingResultSync: PendingResultSync?

    init {
        if (apiBaseUrl.isBlank()) {
            val auth = FakeAuthRepository(sessionStore, appScope)
            val results = FakeResultRepository()
            val groups = FakeGroupRepository(auth, results)
            authRepository = auth
            gameRepository = FakeGameRepository()
            resultRepository = results
            groupRepository = groups
            leaderboardRepository = FakeLeaderboardRepository(groups, auth)
            chatRepository = FakeChatRepository(results, auth, groups)
            pendingResultSync = null
        } else {
            // The HTTP client needs the session (token) and the auth repository needs the client:
            // the lambdas below run per request, long after `auth` is assigned.
            lateinit var auth: RemoteAuthRepository
            val client = ApiClient.okHttpClient(
                tokenProvider = { auth.session.value?.token },
                onUnauthorized = { token -> auth.onTokenRejected(token) },
            )
            val api = ApiClient.create(apiBaseUrl, client)
            auth = RemoteAuthRepository(api, sessionStore, appScope)
            val results = RemoteResultRepository(
                api = api,
                session = auth.session,
                pending = DataStorePendingResultStore(context),
                scheduler = WorkManagerPendingResultScheduler(context),
                scope = appScope,
            )
            val socket = ChatSocket(
                client = client,
                baseUrl = apiBaseUrl,
                tokenProvider = { auth.session.value?.token },
                onUnauthorized = { token -> auth.onTokenRejected(token) },
                scope = appScope,
            )
            authRepository = auth
            gameRepository = RemoteGameRepository(api)
            resultRepository = results
            groupRepository = RemoteGroupRepository(api, auth)
            leaderboardRepository = RemoteLeaderboardRepository(api)
            chatRepository = RemoteChatRepository(api, socket, results, appScope)
            pendingResultSync = results

            // App start with a stored session: tell the server the device's current time zone.
            appScope.launch {
                auth.sessionRestored.first { it }
                if (auth.session.value != null) auth.syncTimezone()
            }
        }
    }

    /** `brovsbro.googleWebClientId` is set: the sign-in screen offers Google. Works with fakes and the real API. */
    val googleSignInEnabled: Boolean get() = googleWebClientId.isNotBlank()

    /** A Google sign-in client bound to [activity] (the account sheet needs one); keep it out of ViewModels. */
    fun googleSignInClient(activity: Context): GoogleSignInClient =
        CredentialManagerGoogleSignInClient(activity, googleWebClientId)

    /**
     * Sign-out half of Google sign-in: forget the chosen account so the next sign-in can pick another.
     * Best effort and fire-and-forget on [appScope] (the screen that asked is gone by the time it
     * finishes); a failure is ignored and never blocks the sign-out itself.
     */
    fun clearGoogleCredentialState() {
        if (!googleSignInEnabled) return
        appScope.launch {
            try {
                googleSignInClient(context.applicationContext).clearState()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Share-target text from MainActivity waiting for the nav host to open the submit screen. */
    val incomingResults = IncomingResultInbox()

    /** Invite codes from `brovsbro://join/CODE` links waiting for the nav host to open the join screen. */
    val incomingInvites = IncomingInviteInbox()
}
