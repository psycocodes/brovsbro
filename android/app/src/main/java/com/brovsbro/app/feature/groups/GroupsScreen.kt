package com.brovsbro.app.feature.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.EmptyState
import com.brovsbro.app.ui.components.ErrorState
import com.brovsbro.app.ui.components.LoadingState
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun GroupsScreen(
    onOpenGroup: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onJoinGroup: () -> Unit,
) {
    val container = appContainer()
    val vm = viewModel { GroupsViewModel(container.groupRepository) }
    val state by vm.state.collectAsStateWithLifecycle()

    // Pick up groups created, joined, or left on other screens.
    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }

    ScreenScaffold(title = "Groups") { padding ->
        val error = state.error
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))
            error != null -> ErrorState(error.message(), onRetry = vm::refresh, modifier = Modifier.padding(padding))
            else -> Column(Modifier.fillMaxSize().padding(padding)) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(onClick = onCreateGroup) { Text("Create group") }
                    OutlinedButton(onClick = onJoinGroup) { Text("Join with code") }
                }
                if (state.groups.isEmpty()) {
                    EmptyState(
                        title = "No groups yet",
                        message = "Create a group for your friends, or join one with an invite code.",
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(Modifier.weight(1f)) {
                        items(state.groups, key = { it.id }) { group ->
                            ListItem(
                                supportingContent = {
                                    val members = if (group.memberCount == 1) "member" else "members"
                                    Text("${group.memberCount} $members · ${group.gameIds.size} games")
                                },
                                trailingContent = { if (group.isClan) ClanBadge() },
                                modifier = Modifier.clickable { onOpenGroup(group.id) },
                            ) { Text(group.name) }
                            HorizontalDivider()
                        }
                        item { PlaceholderNote("group list is unstyled until the design spec lands") }
                    }
                }
            }
        }
    }
}

/** Marks a group that appears on the global board as a clan. */
@Composable
fun ClanBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            "Clan",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
