package com.brovsbro.app.feature.leaderboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.data.model.Period
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.EmptyState
import com.brovsbro.app.ui.components.ErrorState
import com.brovsbro.app.ui.components.LoadingState
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

private fun Period.label() = when (this) {
    Period.DAY -> "Day"
    Period.WEEK -> "Week"
    Period.ALL -> "All time"
}

/** [onOpenGroups] is where the "My group" tab sends people who are in no group yet. */
@Composable
fun LeaderboardScreen(onOpenGroups: () -> Unit) {
    val container = appContainer()
    val vm = viewModel {
        LeaderboardViewModel(container.leaderboardRepository, container.groupRepository, container.authRepository)
    }
    val state by vm.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }

    ScreenScaffold(title = "Leaderboard") { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = state.tab.ordinal) {
                LeaderboardTab.entries.forEach { tab ->
                    Tab(selected = state.tab == tab, onClick = { vm.selectTab(tab) }, text = { Text(tab.title) })
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Period.entries.forEach { period ->
                    FilterChip(
                        selected = state.period == period,
                        onClick = { vm.selectPeriod(period) },
                        label = { Text(period.label()) },
                    )
                }
            }
            if (state.tab == LeaderboardTab.MY_GROUP && state.groups.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.groups, key = { it.id }) { group ->
                        FilterChip(
                            selected = group.id == state.groupId,
                            onClick = { vm.selectGroup(group.id) },
                            label = { Text(group.name) },
                        )
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val error = state.error
                when {
                    error != null -> ErrorState(error.message(), onRetry = vm::retry)
                    state.isLoading -> LoadingState()
                    state.tab == LeaderboardTab.MY_GROUP && state.groups.isEmpty() -> EmptyState(
                        title = "No group yet",
                        message = "Create a group or join one with an invite code to see how your friends rank.",
                        actionLabel = "Go to groups",
                        onAction = onOpenGroups,
                    )
                    state.rows.isEmpty() -> EmptyState(
                        title = "No scores yet",
                        message = "Finish a game and the board fills up.",
                    )
                    else -> Board(state)
                }
            }
        }
    }
}

@Composable
private fun Board(state: LeaderboardUiState) {
    val listState = rememberLazyListState()
    val pinned = state.pinned
    // My row is pinned at the bottom unless it is already on screen.
    val showPinned by remember(pinned) {
        derivedStateOf {
            pinned != null && listState.layoutInfo.visibleItemsInfo.none { it.key == pinned.key }
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item(key = "note") { PlaceholderNote("board visuals wait for the design spec; scores and streaks come from the backend") }
            items(state.rows, key = { it.key }) { row ->
                BoardListItem(row)
                HorizontalDivider()
            }
        }
        if (showPinned && pinned != null) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                shadowElevation = 8.dp,
            ) { BoardListItem(pinned) }
        }
    }
}

@Composable
private fun BoardListItem(row: BoardRow) {
    ListItem(
        colors = ListItemDefaults.colors(
            containerColor = if (row.isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        ),
        leadingContent = { Text("#${row.rank}") },
        supportingContent = {
            Text(listOfNotNull(row.subtitle, "${row.streakDays}-day streak").joinToString(" · "))
        },
        trailingContent = { Text("${row.points} pts") },
    ) { Text(if (row.isMine && row.subtitle == null) "${row.title} (you)" else row.title) }
}
