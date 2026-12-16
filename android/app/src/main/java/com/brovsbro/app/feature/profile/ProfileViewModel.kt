package com.brovsbro.app.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.MAX_DISPLAY_NAME_LENGTH
import com.brovsbro.app.data.model.User
import com.brovsbro.app.data.repository.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    /** Null while signed out (the nav host is about to leave this screen). */
    val user: User? = null,
    /** What's in the name field; null until the user edits it (then it shows the stored name). */
    val nameDraft: String? = null,
    val isSaving: Boolean = false,
    val error: ProfileError? = null,
) {
    val displayedName: String get() = nameDraft ?: user?.displayName.orEmpty()
    val canSave: Boolean
        get() {
            val name = displayedName.trim()
            return !isSaving && user != null && name.isNotEmpty() &&
                name.length <= MAX_DISPLAY_NAME_LENGTH && name != user.displayName
        }
}

enum class ProfileError { INVALID_NAME, NETWORK, UNKNOWN }

/**
 * [clearGoogleState] runs on every sign-out so the next Google sign-in can pick another account. It must be
 * non-blocking and best effort (it outlives this ViewModel); a failure there never blocks the sign-out.
 */
class ProfileViewModel(
    private val auth: AuthRepository,
    private val clearGoogleState: () -> Unit = {},
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState(user = auth.session.value?.user))
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            auth.session.collect { session ->
                _state.update { it.copy(user = session?.user) }
            }
        }
        // Refresh streak/points from the backend; failures keep the cached user.
        viewModelScope.launch {
            try {
                auth.me()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun onNameChange(value: String) {
        _state.update { it.copy(nameDraft = value.take(MAX_DISPLAY_NAME_LENGTH), error = null) }
    }

    fun saveName() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                auth.updateDisplayName(s.displayedName.trim())
                _state.update { it.copy(isSaving = false, nameDraft = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = when (e) {
                    is AuthException.InvalidDisplayName -> ProfileError.INVALID_NAME
                    is AuthException.Network -> ProfileError.NETWORK
                    else -> ProfileError.UNKNOWN
                }
                _state.update { it.copy(isSaving = false, error = error) }
            }
        }
    }

    /** The nav host sends the user to Sign-in once the session goes null. */
    fun signOut() {
        clearGoogleState()
        viewModelScope.launch { auth.signOut() }
    }
}
