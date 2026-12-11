package com.brovsbro.app.feature.submit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

/**
 * Submit a result that arrived from outside the game WebView: shared from a Custom Tab / another
 * app (share target) or pasted from the clipboard. Placeholder visuals until there is a design spec.
 */
@Composable
fun SubmitResultScreen(
    text: String,
    source: CaptureSource,
    onBack: () -> Unit,
    onOpenChat: (gameId: String) -> Unit,
    onDone: () -> Unit,
) {
    val container = appContainer()
    val vm = viewModel(key = "submit-${source.name}-${text.hashCode()}") {
        SubmitResultViewModel(text, source, container.gameRepository, container.resultRepository)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    SubmitResultContent(
        state = state,
        onBack = onBack,
        onSelectGame = vm::selectGame,
        onChangeGame = vm::requestPicker,
        onSubmit = vm::submit,
        onOpenChat = onOpenChat,
        onDone = onDone,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SubmitResultContent(
    state: SubmitResultUiState,
    onBack: () -> Unit,
    onSelectGame: (String) -> Unit,
    onChangeGame: () -> Unit,
    onSubmit: () -> Unit,
    onOpenChat: (String) -> Unit,
    onDone: () -> Unit,
) {
    ScreenScaffold(title = "Submit result", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PlaceholderNote("submit-result visuals pending design")

            if (state.text.isBlank()) {
                Text("Nothing to submit. Share a game result to Bro vs Bro, or copy it and use Paste.")
                OutlinedButton(onClick = onBack) { Text("Back") }
                return@Column
            }

            Text("Result", style = MaterialTheme.typography.titleSmall)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(state.text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }

            if (state.loading) {
                CircularProgressIndicator()
                return@Column
            }

            val submitted = state.status as? SubmitStatus.Submitted
            if (submitted != null) {
                val game = state.selectedGame
                Text(submitted.outcome.summary(), style = MaterialTheme.typography.titleMedium)
                game?.let { Text(it.name, style = MaterialTheme.typography.bodyMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (game != null && submitted.outcome.unlocksChat) {
                        Button(onClick = { onOpenChat(game.id) }) { Text("Open chat") }
                    }
                    OutlinedButton(onClick = onDone) { Text("Done") }
                }
                return@Column
            }

            Text("Game", style = MaterialTheme.typography.titleSmall)
            if (state.showPicker) {
                Text(
                    if (state.matches.isEmpty()) "Couldn't tell which game this is. Pick one:"
                    else "This could be more than one game. Pick one:",
                    style = MaterialTheme.typography.bodyMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.games.forEach { game ->
                        FilterChip(
                            selected = game.id == state.selectedGameId,
                            onClick = { onSelectGame(game.id) },
                            label = { Text(game.name) },
                        )
                    }
                }
            } else {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(state.selectedGame?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onChangeGame) { Text("Change") }
                }
            }

            (state.status as? SubmitStatus.Failed)?.let {
                Text(it.message, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = onSubmit,
                enabled = state.canSubmit,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.status == SubmitStatus.Submitting) "Submitting..." else "Submit")
            }
        }
    }
}
