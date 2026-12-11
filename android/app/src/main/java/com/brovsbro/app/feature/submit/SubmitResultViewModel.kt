package com.brovsbro.app.feature.submit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.game.GameMatch
import com.brovsbro.app.game.MatchConfidence
import com.brovsbro.app.game.ShareTextGameMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SubmitStatus {
    data object Idle : SubmitStatus
    data object Submitting : SubmitStatus
    /** [outcome] says whether it counted, was already in, or is waiting for the network. */
    data class Submitted(val outcome: SubmitOutcome) : SubmitStatus
    data class Failed(val message: String) : SubmitStatus
}

data class SubmitResultUiState(
    val text: String,
    val loading: Boolean = true,
    /** Whole catalog; matched games first, so the picker can show likely candidates on top. */
    val games: List<Game> = emptyList(),
    val matches: List<GameMatch> = emptyList(),
    val selectedGameId: String? = null,
    /** True when the player tapped "Change" on an auto-detected game. */
    val pickerRequested: Boolean = false,
    val status: SubmitStatus = SubmitStatus.Idle,
) {
    val selectedGame: Game? get() = games.firstOrNull { it.id == selectedGameId }

    /** Picker shows when nothing is selected (unknown/ambiguous text) or the player asked to change. */
    val showPicker: Boolean get() = !loading && status !is SubmitStatus.Submitted && (selectedGame == null || pickerRequested)

    val canSubmit: Boolean
        get() = !loading && text.isNotBlank() && selectedGame != null &&
            status != SubmitStatus.Submitting && status !is SubmitStatus.Submitted
}

/**
 * Backs the "Submit result" screen: result text that came from the share sheet or the clipboard,
 * a best-guess game ([ShareTextGameMatcher]), and a Submit button that sends a [CapturedResult]
 * with [source] to [ResultRepository].
 */
class SubmitResultViewModel(
    text: String,
    private val source: CaptureSource,
    private val games: GameRepository,
    private val results: ResultRepository,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _state = MutableStateFlow(SubmitResultUiState(text = text))
    val state: StateFlow<SubmitResultUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val catalog = games.games()
            val matches = ShareTextGameMatcher(catalog).match(text)
            _state.update {
                it.copy(
                    loading = false,
                    games = orderMatchedFirst(catalog, matches),
                    matches = matches,
                    selectedGameId = autoSelect(matches),
                )
            }
        }
    }

    fun selectGame(gameId: String) {
        _state.update { current ->
            if (current.games.none { it.id == gameId } || current.status == SubmitStatus.Submitting) current
            else current.copy(selectedGameId = gameId, pickerRequested = false, status = SubmitStatus.Idle)
        }
    }

    fun requestPicker() {
        _state.update { it.copy(pickerRequested = true) }
    }

    fun submit() {
        val current = _state.value
        val gameId = current.selectedGameId
        if (!current.canSubmit || gameId == null) return
        _state.update { it.copy(status = SubmitStatus.Submitting) }
        viewModelScope.launch {
            val status = try {
                SubmitStatus.Submitted(results.submit(CapturedResult(gameId, current.text, source, clock())))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SubmitStatus.Failed(e.message ?: "Could not submit the result")
            }
            _state.update { it.copy(status = status) }
        }
    }

    private companion object {
        /** One clear winner: the only HIGH match, or (with no HIGH) the only match at all. */
        fun autoSelect(matches: List<GameMatch>): String? {
            val high = matches.filter { it.confidence == MatchConfidence.HIGH }
            return when {
                high.size == 1 -> high.single().gameId
                high.isEmpty() && matches.size == 1 -> matches.single().gameId
                else -> null
            }
        }

        fun orderMatchedFirst(catalog: List<Game>, matches: List<GameMatch>): List<Game> {
            val rank = matches.withIndex().associate { (i, m) -> m.gameId to i }
            return catalog.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
        }
    }
}
