package com.brovsbro.app.feature.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** "Hostel 4B 4/6": the group that is furthest along on a game. */
data class GroupProgressLabel(val groupName: String, val membersDone: Int, val membersTotal: Int) {
    val text: String get() = "$groupName $membersDone/$membersTotal"
}

data class TodayGame(
    val game: Game,
    val done: Boolean,
    val groupProgress: GroupProgressLabel? = null,
)

data class TodayUiState(
    /** True until the first load finishes. */
    val isLoading: Boolean = true,
    /** Set only when the game catalog could not be loaded. */
    val error: Boolean = false,
    val items: List<TodayGame> = emptyList(),
    val streakDays: Int = 0,
    /** False when the user is in no groups: the list is the full catalog. */
    val hasGroups: Boolean = false,
    /** Groups could not be loaded; the list falls back to the full catalog without progress. */
    val groupsUnavailable: Boolean = false,
)

/**
 * Today = union of the games of all my groups (the full catalog if I'm in none), each with my
 * done state and the best group progress. All counts come from the repositories; nothing is
 * computed or scored here.
 */
class TodayViewModel(
    private val games: GameRepository,
    private val groups: GroupRepository,
    private val results: ResultRepository,
    private val auth: AuthRepository,
) : ViewModel() {

    private class Loaded(
        val catalog: List<Game>,
        val hasGroups: Boolean,
        val groupsUnavailable: Boolean,
        /** gameId -> best group progress */
        val progress: Map<String, GroupProgressLabel>,
        val gameIds: Set<String>?,
    )

    private val loaded = MutableStateFlow<Loaded?>(null)
    private val failed = MutableStateFlow(false)
    private var loadJob: Job? = null

    val state: StateFlow<TodayUiState> =
        combine(loaded, failed, results.completedToday, auth.session) { l, failed, done, session ->
            val streak = session?.user?.streakDays ?: 0
            when {
                l != null -> TodayUiState(
                    isLoading = false,
                    items = l.catalog
                        .filter { l.gameIds == null || it.id in l.gameIds }
                        .map { TodayGame(it, it.id in done, l.progress[it.id]) },
                    streakDays = streak,
                    hasGroups = l.hasGroups,
                    groupsUnavailable = l.groupsUnavailable,
                )
                failed -> TodayUiState(isLoading = false, error = true, streakDays = streak)
                else -> TodayUiState(streakDays = streak)
            }
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            TodayUiState(streakDays = auth.session.value?.user?.streakDays ?: 0),
        )

    init {
        // Group progress depends on what I finished, so reload when completions change.
        viewModelScope.launch { results.completedToday.collect { refresh() } }
    }

    fun refresh() {
        loadJob?.cancel()
        if (loaded.value == null) failed.value = false
        loadJob = viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val catalog = try {
            games.games()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (loaded.value == null) failed.value = true
            return
        }
        failed.value = false

        val myGroups = try {
            groups.myGroups()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loaded.value = Loaded(catalog, hasGroups = false, groupsUnavailable = true, progress = emptyMap(), gameIds = null)
            return
        }

        val progress = HashMap<String, GroupProgressLabel>()
        coroutineScope {
            myGroups.map { g ->
                async {
                    try {
                        g to groups.today(g.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null // one failing group should not hide the others
                    }
                }
            }.awaitAll().filterNotNull().forEach { (group, rows) ->
                rows.forEach { row ->
                    val candidate = GroupProgressLabel(group.name, row.membersDone, row.membersTotal)
                    val best = progress[row.gameId]
                    if (best == null || candidate.isBetterThan(best)) progress[row.gameId] = candidate
                }
            }
        }
        loaded.value = Loaded(
            catalog = catalog,
            hasGroups = myGroups.isNotEmpty(),
            groupsUnavailable = false,
            progress = progress,
            gameIds = if (myGroups.isEmpty()) null else myGroups.flatMap { it.gameIds }.toSet(),
        )
    }

    private fun GroupProgressLabel.isBetterThan(other: GroupProgressLabel): Boolean {
        // Compare fractions without division: a/b > c/d  <=>  a*d > c*b. Empty groups never win.
        val lhs = membersDone.toLong() * other.membersTotal
        val rhs = other.membersDone.toLong() * membersTotal
        return if (lhs != rhs) lhs > rhs else membersDone > other.membersDone
    }
}
