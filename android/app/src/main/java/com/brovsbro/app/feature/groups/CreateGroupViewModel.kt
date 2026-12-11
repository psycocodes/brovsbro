package com.brovsbro.app.feature.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.MAX_GROUP_NAME_LENGTH
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CreateGroupUiState(
    val name: String = "",
    val games: List<Game> = emptyList(),
    val gamesLoading: Boolean = true,
    val gamesError: GroupError? = null,
    val selected: Set<String> = emptySet(),
    val isSubmitting: Boolean = false,
    /** Turns on once the user tries to submit, so an untouched form isn't covered in errors. */
    val showValidation: Boolean = false,
    val submitError: GroupError? = null,
    /** Set on success; the screen navigates to this group's detail. */
    val createdGroupId: String? = null,
) {
    val nameValid: Boolean get() = name.trim().isNotEmpty()
    val gamesValid: Boolean get() = selected.isNotEmpty()
    val canSubmit: Boolean get() = !isSubmitting && !gamesLoading && createdGroupId == null
    val nameError: GroupError? get() = if (showValidation && !nameValid) GroupError.INVALID_NAME else null
    val gamesValidationError: GroupError? get() = if (showValidation && !gamesValid) GroupError.NO_GAMES else null
}

class CreateGroupViewModel(
    private val groups: GroupRepository,
    private val games: GameRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(CreateGroupUiState())
    val state: StateFlow<CreateGroupUiState> = _state.asStateFlow()

    init {
        loadGames()
    }

    fun loadGames() {
        _state.update { it.copy(gamesLoading = true, gamesError = null) }
        viewModelScope.launch {
            groupCall { games.games() }
                .onSuccess { list -> _state.update { it.copy(games = list, gamesLoading = false) } }
                .onFailure { e -> _state.update { it.copy(gamesLoading = false, gamesError = e.toGroupError()) } }
        }
    }

    fun onNameChange(value: String) {
        _state.update { it.copy(name = value.take(MAX_GROUP_NAME_LENGTH), submitError = null) }
    }

    fun toggleGame(gameId: String) {
        _state.update {
            it.copy(
                selected = if (gameId in it.selected) it.selected - gameId else it.selected + gameId,
                submitError = null,
            )
        }
    }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        if (!s.nameValid || !s.gamesValid) {
            _state.update { it.copy(showValidation = true) }
            return
        }
        _state.update { it.copy(isSubmitting = true, submitError = null) }
        // Keep catalog order rather than tap order.
        val ids = s.games.map { it.id }.filter { it in s.selected }
        viewModelScope.launch {
            groupCall { groups.create(s.name.trim(), ids) }
                .onSuccess { g -> _state.update { it.copy(isSubmitting = false, createdGroupId = g.id) } }
                .onFailure { e -> _state.update { it.copy(isSubmitting = false, submitError = e.toGroupError()) } }
        }
    }

    /** The screen calls this after navigating, so the effect doesn't re-fire. */
    fun onCreatedHandled() {
        _state.update { it.copy(createdGroupId = null) }
    }
}
