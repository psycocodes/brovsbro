package com.brovsbro.app.data.remote

import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.ResultException
import com.brovsbro.app.data.model.Session
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.data.repository.ResultRepository
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * `POST /results` + `GET /results/today`.
 *
 * - [completedToday] mirrors `GET /results/today`: refreshed after every submit, whenever a user
 *   signs in (app start included) and on request ([refresh], e.g. on a `chat_unlocked` frame). It is
 *   emptied on sign-out.
 * - A submit that fails with an IO error is queued in [pending] and retried through [scheduler]
 *   (WorkManager, network-connected). The call then returns [SubmitOutcome.QueuedOffline]: from the
 *   player's view the result is captured. Server-side idempotency makes retries safe.
 * - A server answer of `accepted: false` throws [ResultException.Rejected].
 *
 * [session] supplies the current user; [scope] must outlive the repository.
 */
class RemoteResultRepository(
    private val api: BroVsBroApi,
    private val session: StateFlow<Session?>,
    private val pending: PendingResultStore,
    private val scheduler: PendingResultScheduler,
    scope: CoroutineScope,
    private val timezoneId: () -> String = { ZoneId.systemDefault().id },
    private val clock: () -> Long = System::currentTimeMillis,
) : ResultRepository, PendingResultSync {

    private val completed = MutableStateFlow<Set<String>>(emptySet())
    override val completedToday: StateFlow<Set<String>> = completed.asStateFlow()

    private val flushLock = Mutex()

    init {
        // New user (or none): drop the previous user's state; a signed-in user gets fresh state and a queue flush.
        scope.launch {
            session.map { it?.user?.id }.distinctUntilChanged().collect { userId ->
                completed.value = emptySet()
                if (userId != null) {
                    refresh()
                    if (pending.all().any { it.userId == userId }) scheduler.schedule()
                }
            }
        }
    }

    override suspend fun submit(result: CapturedResult): SubmitOutcome {
        val userId = session.value?.user?.id ?: throw ResultException.NotSignedIn()
        val request = result.toRequest(timezoneId())
        val response = try {
            apiCall { api.submitResult(request) }
        } catch (e: ApiException.Io) {
            pending.add(PendingResult(UUID.randomUUID().toString(), userId, request, clock()))
            scheduler.schedule()
            return SubmitOutcome.QueuedOffline
        } catch (e: ApiException.Http) {
            throw e.toResultException()
        }
        return onResponse(request.gameId, response)
    }

    override suspend fun refresh() {
        try {
            val today = apiCall { api.listTodayResults(timezoneId()) }
            completed.value = today.map { it.gameId }.toSet()
        } catch (_: ApiException) {
            // Keep what we have; the next trigger retries.
        }
    }

    override suspend fun flushPending(): Boolean = flushLock.withLock {
        val userId = session.value?.user?.id ?: return true
        val now = clock()
        var retryLater = false
        var sentAny = false
        for (entry in pending.all()) {
            if (entry.userId != userId) continue
            if (now - entry.queuedAtMillis > MAX_PENDING_AGE_MILLIS) {
                // Yesterday's puzzle would be rejected as WRONG_PUZZLE anyway.
                pending.remove(entry.id)
                continue
            }
            try {
                apiCall { api.submitResult(entry.request) }
                pending.remove(entry.id)
                sentAny = true
            } catch (e: ApiException.Io) {
                retryLater = true
                break
            } catch (e: ApiException.Http) {
                when {
                    // Signed out by the interceptor: keep it for when this user signs in again.
                    e.status == 401 -> break
                    e.status == 429 || e.status >= 500 -> retryLater = true
                    // The server will never accept this request; do not loop on it.
                    else -> pending.remove(entry.id)
                }
            }
        }
        if (sentAny) refresh()
        !retryLater
    }

    private suspend fun onResponse(gameId: String, response: SubmitResultResponseDto): SubmitOutcome {
        if (!response.accepted) throw ResultException.Rejected(response.reason)
        // Unlock the UI right away, then let the server's list be the truth.
        if (response.chatUnlocked) completed.value = completed.value + gameId
        refresh()
        return SubmitOutcome.Accepted(response.score?.points, response.duplicate, response.chatUnlocked)
    }

    private companion object {
        const val MAX_PENDING_AGE_MILLIS = 2 * 24 * 60 * 60 * 1000L
    }
}
