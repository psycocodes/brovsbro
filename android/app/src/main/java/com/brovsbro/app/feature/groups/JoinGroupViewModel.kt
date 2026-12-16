package com.brovsbro.app.feature.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.normalizeInviteCode
import com.brovsbro.app.data.repository.GroupRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class JoinGroupUiState(
    val code: String = "",
    val isLoading: Boolean = false,
    val error: GroupError? = null,
    /** Set on success; the screen navigates to this group's detail. */
    val joinedGroupId: String? = null,
) {
    val canSubmit: Boolean get() = !isLoading && code.isNotEmpty() && joinedGroupId == null
}

/** [initialCode] prefills the field (invite links); it is not submitted until the player taps Join. */
class JoinGroupViewModel(private val groups: GroupRepository, initialCode: String = "") : ViewModel() {
    private val _state = MutableStateFlow(JoinGroupUiState(code = normalizeInviteCode(initialCode)))
    val state: StateFlow<JoinGroupUiState> = _state.asStateFlow()

    fun onCodeChange(value: String) {
        _state.update { it.copy(code = normalizeInviteCode(value), error = null) }
    }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            groupCall { groups.join(s.code) }
                .onSuccess { g -> _state.update { it.copy(isLoading = false, joinedGroupId = g.id) } }
                .onFailure { e -> _state.update { it.copy(isLoading = false, error = e.toGroupError()) } }
        }
    }

    fun onJoinedHandled() {
        _state.update { it.copy(joinedGroupId = null) }
    }
}
