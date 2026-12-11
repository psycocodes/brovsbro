package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.repository.GameRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * `GET /games`, cached in memory for the life of the process: the catalog changes with backend
 * deploys, not during a session. A failed load is not cached, so the next call retries.
 */
class RemoteGameRepository(private val api: BroVsBroApi) : GameRepository {
    private val lock = Mutex()
    private var cache: List<Game>? = null

    override suspend fun games(): List<Game> = lock.withLock {
        cache ?: try {
            apiCall { api.listGames() }.map { it.toDomain() }.also { cache = it }
        } catch (e: ApiException) {
            throw e.toGameException()
        }
    }

    override suspend fun game(id: String): Game? = games().firstOrNull { it.id == id }
}
