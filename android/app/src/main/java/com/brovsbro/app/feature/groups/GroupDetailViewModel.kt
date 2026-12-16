package com.brovsbro.app.feature.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.GroupTodayProgress
import com.brovsbro.app.data.model.MAX_GROUP_NAME_LENGTH
import com.brovsbro.app.data.model.PlayerLeaderboardEntry
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.LeaderboardRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One "Wordle 4/6 done" row. */
data class GroupGameRow(val game: Game, val progress: GroupTodayProgress)

data class GroupDetailUiState(
    /** True until the first load finishes; later refreshes keep the content on screen. */
    val isLoading: Boolean = true,
    /** Set only when there is nothing to show. */
    val error: GroupError? = null,
    val detail: GroupDetail? = null,
    val games: List<GroupGameRow> = emptyList(),
    val board: List<PlayerLeaderboardEntry> = emptyList(),
    /** Full catalog, for the creator's "edit games" picker. */
    val catalog: List<Game> = emptyList(),
    /** A write (clan toggle / games / leave) is in flight. */
    val isWorking: Boolean = false,
    val actionError: GroupError? = null,
    /** The user left the group; the screen pops. */
    val left: Boolean = false,
)

/**
 * Group detail: members, today's per-game progress ("4/6 done"; the group bonus rule itself
 * lives on the backend), group leaderboard, and creator/non-creator actions.
 * Reloads whenever [ResultRepository.completedToday] changes, so finishing a game updates the counts.
 */
class GroupDetailViewModel(
    private val groupId: String,
    private val groups: GroupRepository,
    private val leaderboard: LeaderboardRepository,
    private val gameRepo: GameRepository,
    results: ResultRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(GroupDetailUiState())
    val state: StateFlow<GroupDetailUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch { results.completedToday.collect { refresh() } }
    }

    fun refresh() {
        loadJob?.cancel()
        if (_state.value.detail == null) _state.update { it.copy(isLoading = true, error = null) }
        loadJob = viewModelScope.launch { load() }
    }

    private class Loaded(
        val detail: GroupDetail,
        val today: List<GroupTodayProgress>,
        val catalog: List<Game>,
        val board: List<PlayerLeaderboardEntry>,
    )

    private suspend fun load() {
        groupCall {
            coroutineScope {
                val detail = async { groups.detail(groupId) }
                val today = async { groups.today(groupId) }
                val catalog = async { gameRepo.games() }
                // The board is nice-to-have: a failure shows an empty board, not an error page.
                val board = async { groupCall { leaderboard.groupBoard(groupId).entries }.getOrDefault(emptyList()) }
                Loaded(detail.await(), today.await(), catalog.await(), board.await())
            }
        }.onSuccess { l ->
            _state.update {
                it.copy(
                    isLoading = false,
                    error = null,
                    detail = l.detail,
                    games = rows(l.detail, l.today, l.catalog),
                    board = l.board,
                    catalog = l.catalog,
                )
            }
        }.onFailure { e ->
            if (_state.value.detail == null) _state.update { it.copy(isLoading = false, error = e.toGroupError()) }
        }
    }

    private fun rows(detail: GroupDetail, today: List<GroupTodayProgress>, catalog: List<Game>): List<GroupGameRow> {
        val byId = catalog.associateBy { it.id }
        // Follow the group's own game order; skip ids the catalog no longer knows.
        return detail.gameIds.mapNotNull { id ->
            val game = byId[id] ?: return@mapNotNull null
            val progress = today.firstOrNull { it.gameId == id } ?: return@mapNotNull null
            GroupGameRow(game, progress)
        }
    }

    fun setClan(isClan: Boolean) = write { groups.update(groupId, isClan = isClan) }

    /** Creator only (the repository rejects anyone else with [GroupError.NOT_CREATOR]). A blank or over-long name is rejected before any call. */
    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed == _state.value.detail?.name) return
        if (trimmed.isEmpty() || trimmed.length > MAX_GROUP_NAME_LENGTH) {
            _state.update { it.copy(actionError = GroupError.INVALID_NAME) }
            return
        }
        write { groups.update(groupId, name = trimmed) }
    }

    fun setGames(gameIds: List<String>) = write { groups.update(groupId, gameIds = gameIds) }

    fun leave() {
        if (_state.value.isWorking) return
        _state.update { it.copy(isWorking = true, actionError = null) }
        viewModelScope.launch {
            groupCall { groups.leave(groupId) }
                .onSuccess { _state.update { it.copy(isWorking = false, left = true) } }
                .onFailure { e -> _state.update { it.copy(isWorking = false, actionError = e.toGroupError()) } }
        }
    }

    fun dismissActionError() {
        _state.update { it.copy(actionError = null) }
    }

    private fun write(block: suspend () -> GroupDetail) {
        if (_state.value.isWorking) return
        _state.update { it.copy(isWorking = true, actionError = null) }
        viewModelScope.launch {
            groupCall(block)
                .onSuccess { updated ->
                    _state.update { it.copy(isWorking = false, detail = updated) }
                    refresh() // a game-list change alters today's rows and the board
                }
                .onFailure { e -> _state.update { it.copy(isWorking = false, actionError = e.toGroupError()) } }
        }
    }
}
