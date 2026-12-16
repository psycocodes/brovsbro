package com.brovsbro.app.feature.groups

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun JoinGroupScreen(initialCode: String = "", onBack: () -> Unit, onJoined: (groupId: String) -> Unit) {
    val container = appContainer()
    val vm = viewModel(key = "group-join-$initialCode") { JoinGroupViewModel(container.groupRepository, initialCode) }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.joinedGroupId) {
        state.joinedGroupId?.let {
            vm.onJoinedHandled()
            onJoined(it)
        }
    }

    ScreenScaffold(title = "Join a group", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Ask a friend for their group's invite code.")
            OutlinedTextField(
                value = state.code,
                onValueChange = vm::onCodeChange,
                label = { Text("Invite code") },
                singleLine = true,
                enabled = !state.isLoading,
                isError = state.error != null,
                supportingText = state.error?.let { { Text(it.message()) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { vm.submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = vm::submit, enabled = state.canSubmit, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.isLoading) "Joining..." else "Join group")
            }
            PlaceholderNote("join screen is unstyled until the design spec lands")
        }
    }
}
