package com.brovsbro.app.feature.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun CreateGroupScreen(onBack: () -> Unit, onCreated: (groupId: String) -> Unit) {
    val container = appContainer()
    val vm = viewModel { CreateGroupViewModel(container.groupRepository, container.gameRepository) }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.createdGroupId) {
        state.createdGroupId?.let {
            vm.onCreatedHandled()
            onCreated(it)
        }
    }

    ScreenScaffold(title = "Create group", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = state.name,
                onValueChange = vm::onNameChange,
                label = { Text("Group name") },
                singleLine = true,
                enabled = !state.isSubmitting,
                isError = state.nameError != null,
                supportingText = state.nameError?.let { { Text(it.message()) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Games your group plays", style = MaterialTheme.typography.titleMedium)
            when {
                state.gamesLoading -> Text("Loading games...")
                state.gamesError != null -> {
                    Text(state.gamesError!!.message(), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = vm::loadGames) { Text("Retry") }
                }
                else -> state.games.forEach { game ->
                    ListItem(
                        leadingContent = {
                            Checkbox(checked = game.id in state.selected, onCheckedChange = null)
                        },
                        modifier = Modifier.clickable(enabled = !state.isSubmitting) { vm.toggleGame(game.id) },
                    ) { Text(game.name) }
                }
            }
            state.gamesValidationError?.let {
                Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            state.submitError?.let {
                Text(it.message(), color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = vm::submit, enabled = state.canSubmit, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.isSubmitting) "Creating..." else "Create group")
            }
            PlaceholderNote("create form is unstyled until the design spec lands")
        }
    }
}
