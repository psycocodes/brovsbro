package com.brovsbro.app.feature.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun ProfileScreen(onBack: () -> Unit) {
    val container = appContainer()
    val vm = viewModel { ProfileViewModel(container.authRepository, container::clearGoogleCredentialState) }
    val state by vm.state.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Profile", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val user = state.user
            LabeledValue("Email", user?.email.orEmpty())
            OutlinedTextField(
                value = state.displayedName,
                onValueChange = vm::onNameChange,
                label = { Text("Display name") },
                singleLine = true,
                enabled = !state.isSaving,
                isError = state.error == ProfileError.INVALID_NAME,
                supportingText = state.error?.let { { Text(it.message()) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.saveName() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = vm::saveName, enabled = state.canSave, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.isSaving) "Saving..." else "Save name")
            }
            HorizontalDivider()
            LabeledValue("Streak", "${user?.streakDays ?: 0} days")
            LabeledValue("Total points", "${user?.totalPoints ?: 0}")
            HorizontalDivider()
            OutlinedButton(onClick = vm::signOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
            PlaceholderNote("profile layout is unstyled until the design spec lands")
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun ProfileError.message(): String = when (this) {
    ProfileError.INVALID_NAME -> "Use 1-30 characters."
    ProfileError.NETWORK -> "Can't reach the server. Try again."
    ProfileError.UNKNOWN -> "Something went wrong. Try again."
}
