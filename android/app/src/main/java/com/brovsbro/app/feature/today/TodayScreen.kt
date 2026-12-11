package com.brovsbro.app.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.feature.submit.PasteResultButton
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.ErrorState
import com.brovsbro.app.ui.components.LoadingState
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun TodayScreen(
    onOpenGame: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onPasteResult: (String) -> Unit = {},
) {
    val container = appContainer()
    val vm = viewModel {
        TodayViewModel(
            container.gameRepository,
            container.groupRepository,
            container.resultRepository,
            container.authRepository,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    // Groups may have been created/joined/edited on another screen.
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }

    ScreenScaffold(
        title = "Today",
        actions = {
            PasteResultButton(onPasteResult)
            IconButton(onClick = onOpenProfile) {
                Icon(Icons.Filled.AccountCircle, contentDescription = "Profile")
            }
        },
    ) { padding ->
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))
            state.error -> ErrorState("Couldn't load today's games", onRetry = vm::refresh, modifier = Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                item {
                    Text(
                        "Streak: ${state.streakDays} ${if (state.streakDays == 1) "day" else "days"}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                item {
                    PlaceholderNote(
                        when {
                            state.groupsUnavailable -> "couldn't load your groups; showing every game"
                            !state.hasGroups -> "join or create a group to choose your games; showing every game"
                            else -> "layout is unstyled until the design spec lands"
                        },
                    )
                }
                items(state.items, key = { it.game.id }) { item ->
                    ListItem(
                        supportingContent = {
                            Text(
                                item.groupProgress?.let { "${it.text} done" }
                                    ?: if (item.game.requiresAccount) "Needs an account on the game's site" else "Daily",
                            )
                        },
                        leadingContent = {
                            Icon(
                                if (item.done) Icons.Filled.CheckCircle else Icons.Filled.PlayArrow,
                                contentDescription = if (item.done) "Done" else "Not played",
                            )
                        },
                        trailingContent = {
                            if (item.done) TextButton(onClick = { onOpenChat(item.game.id) }) { Text("Chat") }
                        },
                        modifier = Modifier.clickable { onOpenGame(item.game.id) },
                    ) { Text(item.game.name) }
                    HorizontalDivider()
                }
            }
        }
    }
}
