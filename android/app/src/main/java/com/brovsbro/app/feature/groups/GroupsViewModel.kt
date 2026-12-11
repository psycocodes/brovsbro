package com.brovsbro.app.feature.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.repository.GroupRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GroupsUiState(
    /** True only until the first load finishes; later refreshes keep showing the list. */
    val isLoading: Boolean = true,
    val groups: List<GroupSummary> = emptyList(),
    /** Set only when there is nothing to show (first load failed). */
    val error: GroupError? = null,
)

class GroupsViewModel(private val repo: GroupRepository) : ViewModel() {
    private val _state = MutableStateFlow(GroupsUiState())
    val state: StateFlow<GroupsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var loaded = false

    init {
        refresh()
    }

    /** Also called when the screen resumes, so groups created/joined elsewhere show up. */
    fun refresh() {
        loadJob?.cancel()
        if (!loaded) _state.update { it.copy(isLoading = true, error = null) }
        loadJob = viewModelScope.launch {
            groupCall { repo.myGroups() }
                .onSuccess { list ->
                    loaded = true
                    _state.value = GroupsUiState(isLoading = false, groups = list)
                }
                .onFailure { e ->
                    if (!loaded) _state.value = GroupsUiState(isLoading = false, error = e.toGroupError())
                }
        }
    }
}
