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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.ResultRepository
import com.brovsbro.app.feature.submit.PasteResultButton
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TodayGame(val game: Game, val done: Boolean)

class TodayViewModel(
    private val games: GameRepository,
    results: ResultRepository,
) : ViewModel() {
    private val catalog = MutableStateFlow<List<Game>>(emptyList())

    val items: StateFlow<List<TodayGame>> =
        combine(catalog, results.completedToday) { list, done -> list.map { TodayGame(it, it.id in done) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch { catalog.value = games.games() }
    }
}

@Composable
fun TodayScreen(
    onOpenGame: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenProfile: () -> Unit,
    onPasteResult: (String) -> Unit = {},
) {
    val container = appContainer()
    val vm = viewModel { TodayViewModel(container.gameRepository, container.resultRepository) }
    val items by vm.items.collectAsStateWithLifecycle()

    ScreenScaffold(
        title = "Today",
        actions = {
            PasteResultButton(onPasteResult)
            IconButton(onClick = onOpenProfile) {
                Icon(Icons.Filled.AccountCircle, contentDescription = "Profile")
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { PlaceholderNote("game list should come from the group's chosen games") }
            items(items, key = { it.game.id }) { item ->
                ListItem(
                    supportingContent = {
                        Text(if (item.game.requiresAccount) "Needs an account on the game's site" else "Daily")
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
