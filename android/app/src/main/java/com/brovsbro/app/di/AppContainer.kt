package com.brovsbro.app.di

import com.brovsbro.app.data.fake.FakeGameRepository
import com.brovsbro.app.data.fake.FakeGroupRepository
import com.brovsbro.app.data.fake.FakeLeaderboardRepository
import com.brovsbro.app.data.fake.FakeResultRepository
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import com.brovsbro.app.data.repository.ResultRepository

/**
 * Manual dependency container. Everything is a fake until the backend API exists;
 * replace one binding at a time as real endpoints land.
 */
class AppContainer {
    val gameRepository: GameRepository = FakeGameRepository()
    val groupRepository: GroupRepository = FakeGroupRepository()
    val leaderboardRepository: LeaderboardRepository = FakeLeaderboardRepository()
    val resultRepository: ResultRepository = FakeResultRepository()
}
