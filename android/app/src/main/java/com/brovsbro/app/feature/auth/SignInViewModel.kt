package com.brovsbro.app.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.AuthException
import com.brovsbro.app.data.model.CODE_LENGTH
import com.brovsbro.app.data.model.isPlausibleEmail
import com.brovsbro.app.data.model.normalizeEmail
import com.brovsbro.app.data.repository.AuthRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SignInStep { EMAIL, CODE }

enum class SignInError { INVALID_EMAIL, INVALID_CODE, RATE_LIMITED, NETWORK, UNKNOWN }

data class SignInUiState(
    val step: SignInStep = SignInStep.EMAIL,
    val email: String = "",
    val code: String = "",
    val isLoading: Boolean = false,
    val error: SignInError? = null,
    /** From `Retry-After`, set with [SignInError.RATE_LIMITED] when the server said how long to wait. */
    val retryAfterSeconds: Int? = null,
    /** Seconds until "resend" is allowed again; 0 means allowed. */
    val resendSecondsLeft: Int = 0,
) {
    val canSubmitEmail: Boolean get() = !isLoading && isPlausibleEmail(email)
    val canSubmitCode: Boolean get() = !isLoading && code.length == CODE_LENGTH
    val canResend: Boolean get() = !isLoading && resendSecondsLeft == 0
}

/**
 * Two-step sign-in: email, then the 6-digit code. Success is observed through
 * [AuthRepository.session] (the nav host reacts to it), not through this state.
 */
class SignInViewModel(
    private val auth: AuthRepository,
    private val resendCooldownSeconds: Int = DEFAULT_RESEND_COOLDOWN_SECONDS,
) : ViewModel() {

    private val _state = MutableStateFlow(SignInUiState())
    val state: StateFlow<SignInUiState> = _state.asStateFlow()

    private var cooldownJob: Job? = null

    fun onEmailChange(value: String) {
        _state.update { it.copy(email = value.trim(), error = null, retryAfterSeconds = null) }
    }

    fun onCodeChange(value: String) {
        val digits = value.filter { it in '0'..'9' }.take(CODE_LENGTH)
        _state.update { it.copy(code = digits, error = null, retryAfterSeconds = null) }
        if (digits.length == CODE_LENGTH) submitCode()
    }

    fun submitEmail() {
        val s = _state.value
        if (!s.canSubmitEmail) return
        val email = normalizeEmail(s.email)
        launchRequest {
            auth.startSignIn(email)
            _state.update {
                it.copy(step = SignInStep.CODE, email = email, code = "", isLoading = false)
            }
            startCooldown()
        }
    }

    fun submitCode() {
        val s = _state.value
        if (s.step != SignInStep.CODE || !s.canSubmitCode) return
        launchRequest(onError = { _state.update { it.copy(code = "") } }) {
            auth.verify(s.email, s.code)
            _state.update { it.copy(isLoading = false) }
        }
    }

    fun resend() {
        val s = _state.value
        if (s.step != SignInStep.CODE || !s.canResend) return
        launchRequest {
            auth.startSignIn(s.email)
            _state.update { it.copy(isLoading = false, code = "") }
            startCooldown()
        }
    }

    /** Back to the email step so the user can fix a typo. */
    fun changeEmail() {
        if (_state.value.isLoading) return
        cooldownJob?.cancel()
        _state.update {
            it.copy(step = SignInStep.EMAIL, code = "", error = null, retryAfterSeconds = null, isLoading = false, resendSecondsLeft = 0)
        }
    }

    private fun launchRequest(onError: () -> Unit = {}, block: suspend () -> Unit) {
        _state.update { it.copy(isLoading = true, error = null, retryAfterSeconds = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError()
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = e.toSignInError(),
                        retryAfterSeconds = (e as? AuthException.RateLimited)?.retryAfterSeconds,
                    )
                }
            }
        }
    }

    private fun startCooldown() {
        cooldownJob?.cancel()
        if (resendCooldownSeconds <= 0) return
        _state.update { it.copy(resendSecondsLeft = resendCooldownSeconds) }
        cooldownJob = viewModelScope.launch {
            repeat(resendCooldownSeconds) { _ ->
                delay(1_000)
                _state.update { it.copy(resendSecondsLeft = it.resendSecondsLeft - 1) }
            }
        }
    }

    private fun Exception.toSignInError(): SignInError = when (this) {
        is AuthException.InvalidEmail -> SignInError.INVALID_EMAIL
        is AuthException.InvalidCode -> SignInError.INVALID_CODE
        is AuthException.RateLimited -> SignInError.RATE_LIMITED
        is AuthException.Network -> SignInError.NETWORK
        else -> SignInError.UNKNOWN
    }

    companion object {
        const val DEFAULT_RESEND_COOLDOWN_SECONDS = 30
    }
}
