package com.brovsbro.app.feature.leaderboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.ClanLeaderboardEntry
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.LeaderboardException
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.data.model.PlayerLeaderboard
import com.brovsbro.app.data.model.PlayerLeaderboardEntry
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LeaderboardTab(val title: String) {
    PLAYERS("Players"),
    CLANS("Clans"),
    MY_GROUP("My group"),
}

enum class LeaderboardError { NOT_FOUND, NETWORK, UNKNOWN }

fun LeaderboardError.message(): String = when (this) {
    LeaderboardError.NOT_FOUND -> "This group no longer exists"
    LeaderboardError.NETWORK -> "Network problem. Check your connection and try again"
    LeaderboardError.UNKNOWN -> "Something went wrong. Try again"
}

/** One display row, whichever board it came from. Numbers are the backend's, untouched. */
data class BoardRow(
    /** Stable list key, unique across tabs ("p-<userId>", "c-<groupId>"). */
    val key: String,
    val rank: Int,
    val title: String,
    val subtitle: String?,
    val points: Int,
    val streakDays: Int,
    val isMine: Boolean,
)

data class LeaderboardUiState(
    val tab: LeaderboardTab = LeaderboardTab.PLAYERS,
    val period: Period = Period.ALL,
    /** My groups, for the My group tab (picker when more than one). */
    val groups: List<GroupSummary> = emptyList(),
    val groupId: String? = null,
    /** True while the current tab/period has nothing to show yet. */
    val isLoading: Boolean = true,
    val error: LeaderboardError? = null,
    val rows: List<BoardRow> = emptyList(),
    /**
     * My own row, for pinning at the bottom when it is off-screen. For players and my group this
     * is `me` from the contract (it may be outside [rows]); for clans, my best clan in [rows].
     */
    val pinned: BoardRow? = null,
)

/**
 * Leaderboard screen state. Which board is shown is the (tab, period, group) selection; any change
 * reloads. Ranks, points and streaks are displayed as received; there is no scoring here.
 */
class LeaderboardViewModel(
    private val board: LeaderboardRepository,
    private val groups: GroupRepository,
    private val auth: AuthRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(LeaderboardUiState())
    val state: StateFlow<LeaderboardUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var groupsDeferred: Deferred<List<GroupSummary>> = fetchGroups()

    init {
        viewModelScope.launch { publishGroups() }
        load(showLoading = true)
    }

    private fun fetchGroups(): Deferred<List<GroupSummary>> = viewModelScope.async {
        try {
            groups.myGroups()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Waits for my groups and keeps the picker selection valid. */
    private suspend fun publishGroups(): List<GroupSummary> {
        val mine = groupsDeferred.await()
        _state.update { s ->
            s.copy(
                groups = mine,
                groupId = s.groupId?.takeIf { id -> mine.any { it.id == id } } ?: mine.firstOrNull()?.id,
            )
        }
        return mine
    }

    fun selectTab(tab: LeaderboardTab) {
        if (tab == _state.value.tab) return
        _state.update { it.copy(tab = tab) }
        load(showLoading = true)
    }

    fun selectPeriod(period: Period) {
        if (period == _state.value.period) return
        _state.update { it.copy(period = period) }
        load(showLoading = true)
    }

    fun selectGroup(groupId: String) {
        if (groupId == _state.value.groupId) return
        _state.update { it.copy(groupId = groupId) }
        if (_state.value.tab == LeaderboardTab.MY_GROUP) load(showLoading = true)
    }

    /** Reload the current board without blanking it (screen resume, pull-to-refresh later). */
    fun refresh() {
        groupsDeferred = fetchGroups()
        viewModelScope.launch { publishGroups() }
        load(showLoading = _state.value.error != null)
    }

    fun retry() {
        load(showLoading = true)
    }

    private fun load(showLoading: Boolean) {
        loadJob?.cancel()
        if (showLoading) _state.update { it.copy(isLoading = true, error = null, rows = emptyList(), pinned = null) }
        val tab = _state.value.tab
        val period = _state.value.period
        loadJob = viewModelScope.launch {
            val result = try {
                Result.success(fetch(tab, period))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            result
                .onSuccess { (rows, pinned) ->
                    _state.update { it.copy(isLoading = false, error = null, rows = rows, pinned = pinned) }
                }
                .onFailure { e ->
                    _state.update { s ->
                        // A failed silent refresh keeps what is on screen.
                        if (s.rows.isNotEmpty()) s.copy(isLoading = false)
                        else s.copy(isLoading = false, error = e.toLeaderboardError())
                    }
                }
        }
    }

    private suspend fun fetch(tab: LeaderboardTab, period: Period): Pair<List<BoardRow>, BoardRow?> {
        val myId = auth.session.value?.user?.id
        return when (tab) {
            LeaderboardTab.PLAYERS -> board.players(period).toRows(myId)
            LeaderboardTab.CLANS -> {
                val mine = publishGroups().map { it.id }.toSet()
                val rows = board.clans(period).entries.map { it.toRow(isMine = it.groupId in mine) }
                rows to rows.firstOrNull { it.isMine }
            }
            LeaderboardTab.MY_GROUP -> {
                publishGroups()
                val groupId = _state.value.groupId
                if (groupId == null) emptyList<BoardRow>() to null else board.groupBoard(groupId, period).toRows(myId)
            }
        }
    }
}

private fun PlayerLeaderboard.toRows(myId: String?): Pair<List<BoardRow>, BoardRow?> {
    val mineId = me?.userId ?: myId
    val rows = entries.map { it.toRow(isMine = it.userId == mineId) }
    return rows to me?.toRow(isMine = true)
}

private fun PlayerLeaderboardEntry.toRow(isMine: Boolean) =
    BoardRow("p-$userId", rank, displayName, subtitle = null, points = points, streakDays = streakDays, isMine = isMine)

private fun ClanLeaderboardEntry.toRow(isMine: Boolean) = BoardRow(
    "c-$groupId", rank, name, subtitle = "$memberCount members", points = points, streakDays = streakDays, isMine = isMine,
)

private fun Throwable.toLeaderboardError(): LeaderboardError = when (this) {
    is LeaderboardException.NotFound -> LeaderboardError.NOT_FOUND
    is LeaderboardException.Network -> LeaderboardError.NETWORK
    else -> LeaderboardError.UNKNOWN
}
