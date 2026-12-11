package com.brovsbro.app.di

import android.content.Context
import com.brovsbro.app.data.fake.FakeAuthRepository
import com.brovsbro.app.data.fake.FakeChatRepository
import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeLeaderboardRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.data.session.DataStoreSessionStore
import com.brovsbro.app.data.session.SessionStore
import com.brovsbro.app.feature.submit.IncomingResultInbox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container. Everything is a fake until the backend API exists;
 * replace one binding at a time as real endpoints land.
 */
class AppContainer(context: Context) {
    /** Lives as long as the process; for repositories that need to outlive a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val sessionStore: SessionStore = DataStoreSessionStore(context)
    val authRepository: AuthRepository = FakeAuthRepository(sessionStore, appScope)
    val gameRepository: GameRepository = FakeGameRepository()
    val resultRepository: ResultRepository = FakeResultRepository()
    val groupRepository: GroupRepository = FakeGroupRepository(authRepository, resultRepository)
    val leaderboardRepository: LeaderboardRepository = FakeLeaderboardRepository(groupRepository, authRepository)
    val chatRepository: ChatRepository = FakeChatRepository(resultRepository, authRepository, groupRepository)

    /** Share-target text from MainActivity waiting for the nav host to open the submit screen. */
    val incomingResults = IncomingResultInbox()
}
