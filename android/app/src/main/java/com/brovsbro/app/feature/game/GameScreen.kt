package com.brovsbro.app.feature.game

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.brovsbro.app.game.ExternalBrowser
import com.brovsbro.app.game.GameWebViewState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.data.model.CaptureSource
import com.brovsbro.app.data.model.CapturedResult
import com.brovsbro.app.data.model.CompletionSignal
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.SubmitOutcome
import com.brovsbro.app.feature.submit.summary
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.game.GameWebView
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.ScreenScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class GameViewModel(
    private val gameId: String,
    games: GameRepository,
    private val results: ResultRepository,
) : ViewModel() {
    private val _game = MutableStateFlow<Game?>(null)
    val game: StateFlow<Game?> = _game.asStateFlow()

    val done: StateFlow<Boolean> = results.completedToday
        .map { gameId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch { _game.value = games.game(gameId) }
    }

    private val _outcome = MutableStateFlow<SubmitOutcome?>(null)

    /** What the last capture came to (score, already in, or queued offline); null until one is submitted. */
    val outcome: StateFlow<SubmitOutcome?> = _outcome.asStateFlow()

    fun onResultCaptured(result: CapturedResult) {
        viewModelScope.launch {
            // Fire and forget: a rejected result must not crash the screen; `done` follows completedToday.
            try {
                _outcome.value = results.submit(result)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** Fallback for games with no share output (e.g. login-gated games, such as GeoGuessr if it returns). */
    fun markDoneManually() = onResultCaptured(
        CapturedResult(gameId, "manual", CaptureSource.MANUAL, System.currentTimeMillis()),
    )
}

@Composable
fun GameScreen(gameId: String, onBack: () -> Unit, onOpenChat: () -> Unit) {
    val container = appContainer()
    val vm = viewModel(key = "game-$gameId") {
        GameViewModel(gameId, container.gameRepository, container.resultRepository)
    }
    val game by vm.game.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val outcome by vm.outcome.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val webState = remember(gameId) { GameWebViewState() }
    var menuOpen by remember { mutableStateOf(false) }
    var showShareBackHint by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = game?.name ?: "",
        onBack = onBack,
        actions = {
            if (!done && game?.completion == CompletionSignal.MANUAL) {
                TextButton(onClick = vm::markDoneManually) { Text("I'm done") }
            }
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Reload") },
                    enabled = game != null,
                    onClick = {
                        menuOpen = false
                        webState.reload()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Open in browser") },
                    enabled = game != null,
                    onClick = {
                        menuOpen = false
                        game?.let {
                            if (ExternalBrowser.open(context, it.url)) showShareBackHint = true
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            if (done) DoneBanner(outcome, onOpenChat)
            else if (outcome == SubmitOutcome.QueuedOffline) QueuedBanner()
            if (showShareBackHint && !done) ShareBackHint(onDismiss = { showShareBackHint = false })
            val current = game
            if (current == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else {
                GameWebView(
                    gameId = current.id,
                    url = current.url,
                    onResultCaptured = vm::onResultCaptured,
                    modifier = Modifier.fillMaxSize(),
                    state = webState,
                )
            }
        }
    }
}

@Composable
private fun DoneBanner(outcome: SubmitOutcome?, onOpenChat: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            // Show the points only for a fresh score; a duplicate or an older result keeps the plain text.
            val points = (outcome as? SubmitOutcome.Accepted)?.takeIf { !it.duplicate }?.score
            Text(
                if (points != null) "Result captured · $points pts. Chat unlocked." else "Result captured. Chat unlocked.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onOpenChat) { Text("Open chat") }
        }
    }
}

@Composable
private fun QueuedBanner() {
    // PLACEHOLDER styling until there is a design spec.
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            SubmitOutcome.QueuedOffline.summary(),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ShareBackHint(onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            // PLACEHOLDER styling until there is a design spec.
            Text(
                "When you finish, tap the game's Share button and choose Bro vs Bro.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("Got it") }
        }
    }
}
