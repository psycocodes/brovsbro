package com.brovsbro.app.data.remote

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.brovsbro.app.BroVsBroApp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * A result that could not be sent (no connection) and waits for a retry. It is tied to the user
 * who captured it: a different user signing in on the same device never submits it.
 * `POST /results` is idempotent, so a retry after an unseen success is harmless.
 */
@Serializable
data class PendingResult(
    val id: String,
    val userId: String,
    val request: SubmitResultRequest,
    val queuedAtMillis: Long,
)

/** Durable queue of [PendingResult]s, oldest first. */
interface PendingResultStore {
    suspend fun add(entry: PendingResult)
    suspend fun all(): List<PendingResult>
    suspend fun remove(id: String)
}

private val Context.pendingDataStore: DataStore<Preferences> by preferencesDataStore(name = "pending_results")

/** DataStore-backed queue: the whole list is one JSON string (it is tiny, usually empty). */
class DataStorePendingResultStore(context: Context) : PendingResultStore {
    private val dataStore = context.applicationContext.pendingDataStore
    private val serializer = ListSerializer(PendingResult.serializer())

    override suspend fun add(entry: PendingResult) = update { it + entry }

    override suspend fun all(): List<PendingResult> = dataStore.data.map { decode(it[KEY]) }.first()

    override suspend fun remove(id: String) = update { list -> list.filterNot { it.id == id } }

    private suspend fun update(transform: (List<PendingResult>) -> List<PendingResult>) {
        dataStore.edit { prefs ->
            prefs[KEY] = ApiJson.encodeToString(serializer, transform(decode(prefs[KEY])))
        }
    }

    private fun decode(raw: String?): List<PendingResult> =
        // A corrupt blob loses the queue rather than crashing every launch.
        raw?.let { runCatching { ApiJson.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    private companion object {
        val KEY = stringPreferencesKey("queue")
    }
}

/** Something that can send queued results; implemented by [RemoteResultRepository]. */
interface PendingResultSync {
    /** Sends what it can. Returns false when a retry later could still help (offline, server trouble). */
    suspend fun flushPending(): Boolean
}

/** Arranges for [PendingResultSync.flushPending] to run once the network is back. */
fun interface PendingResultScheduler {
    fun schedule()
}

/** WorkManager scheduling: one unique job, only while connected, with exponential backoff. */
class WorkManagerPendingResultScheduler(context: Context) : PendingResultScheduler {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    override fun schedule() {
        val request = OneTimeWorkRequestBuilder<ResultSyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private companion object {
        const val WORK_NAME = "pending-results"
    }
}

/** Runs [PendingResultSync.flushPending] from the app container (null when the app runs on fakes). */
class ResultSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val sync = (applicationContext as BroVsBroApp).container.pendingResultSync ?: return Result.success()
        return if (sync.flushPending()) Result.success() else Result.retry()
    }
}
