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

enum class SignInError {
    INVALID_EMAIL, INVALID_CODE, RATE_LIMITED, NETWORK, UNKNOWN,
    GOOGLE_NO_ACCOUNT, GOOGLE_FAILED, GOOGLE_NOT_CONFIGURED,
}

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
    /** A Google client id is configured, so "Continue with Google" is the main action. */
    val googleEnabled: Boolean = false,
    /** Whether the email-code flow may be reached from the Google screen (debug builds only). */
    val emailFallbackAllowed: Boolean = true,
    /** The user chose "Use an email code instead". Irrelevant when [googleEnabled] is false. */
    val emailRequested: Boolean = false,
) {
    val canSubmitEmail: Boolean get() = !isLoading && isPlausibleEmail(email)
    val canSubmitCode: Boolean get() = !isLoading && code.length == CODE_LENGTH
    val canResend: Boolean get() = !isLoading && resendSecondsLeft == 0

    /** The email/code form is on screen: always without Google, otherwise only when asked for. */
    val showEmailFlow: Boolean get() = !googleEnabled || emailRequested
    val canTryGoogle: Boolean get() = googleEnabled && !isLoading
}

/**
 * Sign-in: "Continue with Google" when [googleEnabled], otherwise (or when the user asks for it) two
 * steps, email then the 6-digit code. Success is observed through
 * [AuthRepository.session] (the nav host reacts to it), not through this state.
 */
class SignInViewModel(
    private val auth: AuthRepository,
    private val resendCooldownSeconds: Int = DEFAULT_RESEND_COOLDOWN_SECONDS,
    googleEnabled: Boolean = false,
    emailFallbackAllowed: Boolean = true,
) : ViewModel() {

    private val _state = MutableStateFlow(
        SignInUiState(googleEnabled = googleEnabled, emailFallbackAllowed = emailFallbackAllowed),
    )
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

    /**
     * Asks [google] for an account, then exchanges its id token for a session. A cancelled sheet is
     * silent; every other outcome that does not sign in sets an error. Ignored while a request runs.
     */
    fun signInWithGoogle(google: GoogleSignInClient) {
        if (!_state.value.canTryGoogle) return
        _state.update { it.copy(isLoading = true, error = null, retryAfterSeconds = null) }
        viewModelScope.launch {
            try {
                when (val result = google.signIn()) {
                    is GoogleSignInResult.Success -> {
                        auth.signInWithGoogle(result.idToken)
                        _state.update { it.copy(isLoading = false) }
                    }
                    GoogleSignInResult.Cancelled -> _state.update { it.copy(isLoading = false) }
                    GoogleSignInResult.NoAccount -> failGoogle(SignInError.GOOGLE_NO_ACCOUNT)
                    GoogleSignInResult.Failed -> failGoogle(SignInError.GOOGLE_FAILED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failGoogle(
                    when (e) {
                        is AuthException.Network -> SignInError.NETWORK
                        is AuthException.GoogleNotConfigured -> SignInError.GOOGLE_NOT_CONFIGURED
                        else -> SignInError.GOOGLE_FAILED
                    },
                )
            }
        }
    }

    private fun failGoogle(error: SignInError) {
        _state.update { it.copy(isLoading = false, error = error) }
    }

    /** "Use an email code instead". */
    fun showEmailFlow() {
        if (_state.value.isLoading) return
        _state.update { it.copy(emailRequested = true, error = null, retryAfterSeconds = null) }
    }

    /** Back from the email flow to "Continue with Google". */
    fun showGoogleFlow() {
        if (_state.value.isLoading) return
        cooldownJob?.cancel()
        _state.update {
            it.copy(
                emailRequested = false, step = SignInStep.EMAIL, code = "", error = null,
                retryAfterSeconds = null, resendSecondsLeft = 0,
            )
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
