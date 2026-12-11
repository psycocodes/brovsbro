package com.brovsbro.app.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

/**
 * Email is the single identity (CLAUDE.md). Two steps: email, then the 6-digit code.
 * Success is not reported here: the nav host reacts to the session becoming non-null.
 */
@Composable
fun SignInScreen() {
    val container = appContainer()
    val vm = viewModel { SignInViewModel(container.authRepository) }
    val state by vm.state.collectAsStateWithLifecycle()

    SignInContent(
        state = state,
        onEmailChange = vm::onEmailChange,
        onSubmitEmail = vm::submitEmail,
        onCodeChange = vm::onCodeChange,
        onSubmitCode = vm::submitCode,
        onResend = vm::resend,
        onChangeEmail = vm::changeEmail,
    )
}

@Composable
internal fun SignInContent(
    state: SignInUiState,
    onEmailChange: (String) -> Unit,
    onSubmitEmail: () -> Unit,
    onCodeChange: (String) -> Unit,
    onSubmitCode: () -> Unit,
    onResend: () -> Unit,
    onChangeEmail: () -> Unit,
) {
    ScreenScaffold(
        title = "Bro vs Bro",
        onBack = if (state.step == SignInStep.CODE && !state.isLoading) onChangeEmail else null,
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (state.step) {
                SignInStep.EMAIL -> EmailStep(state, onEmailChange, onSubmitEmail)
                SignInStep.CODE -> CodeStep(state, onCodeChange, onSubmitCode, onResend, onChangeEmail)
            }
            state.error?.let {
                Text(it.message(state.retryAfterSeconds), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (state.isLoading) CircularProgressIndicator()
            PlaceholderNote("sign-in layout and copy are unstyled until the design spec lands")
        }
    }
}

@Composable
private fun EmailStep(state: SignInUiState, onEmailChange: (String) -> Unit, onSubmit: () -> Unit) {
    Text("Sign in with your email", style = MaterialTheme.typography.headlineSmall)
    Text(
        "Same email everywhere: it's your identity across every game. We'll send you a 6-digit code.",
        style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedTextField(
        value = state.email,
        onValueChange = onEmailChange,
        label = { Text("Email") },
        singleLine = true,
        enabled = !state.isLoading,
        isError = state.error == SignInError.INVALID_EMAIL,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onSubmit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onSubmit, enabled = state.canSubmitEmail, modifier = Modifier.fillMaxWidth()) {
        Text("Send code")
    }
}

@Composable
private fun CodeStep(
    state: SignInUiState,
    onCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onResend: () -> Unit,
    onChangeEmail: () -> Unit,
) {
    Text("Enter your code", style = MaterialTheme.typography.headlineSmall)
    Text("We sent a 6-digit code to ${state.email}.", style = MaterialTheme.typography.bodyMedium)
    OutlinedTextField(
        value = state.code,
        onValueChange = onCodeChange,
        label = { Text("6-digit code") },
        singleLine = true,
        enabled = !state.isLoading,
        isError = state.error == SignInError.INVALID_CODE,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = onSubmit, enabled = state.canSubmitCode, modifier = Modifier.fillMaxWidth()) {
        Text("Verify")
    }
    TextButton(onClick = onResend, enabled = state.canResend) {
        Text(if (state.resendSecondsLeft > 0) "Resend code in ${state.resendSecondsLeft}s" else "Resend code")
    }
    TextButton(onClick = onChangeEmail, enabled = !state.isLoading) { Text("Use a different email") }
}

internal fun SignInError.message(retryAfterSeconds: Int? = null): String = when (this) {
    SignInError.INVALID_EMAIL -> "That doesn't look like a valid email."
    SignInError.INVALID_CODE -> "That code didn't work. Check it and try again."
    SignInError.RATE_LIMITED ->
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            // Round up: "in 1 min" for 30 s is honest, "in 0 min" is not.
            "Too many codes requested. Try again in ${(retryAfterSeconds + 59) / 60} min"
        } else {
            "Too many codes requested. Try again in a few minutes."
        }
    SignInError.NETWORK -> "Can't reach the server. Check your connection and try again."
    SignInError.UNKNOWN -> "Something went wrong. Try again."
}
