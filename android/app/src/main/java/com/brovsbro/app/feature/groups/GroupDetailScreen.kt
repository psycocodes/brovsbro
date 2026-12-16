package com.brovsbro.app.feature.groups

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.BuildConfig
import com.brovsbro.app.data.model.Game
import com.brovsbro.app.data.model.GroupDetail
import com.brovsbro.app.data.model.MAX_GROUP_NAME_LENGTH
import com.brovsbro.app.data.model.inviteShareText
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.ErrorState
import com.brovsbro.app.ui.components.LoadingState
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun GroupDetailScreen(groupId: String, onBack: () -> Unit) {
    val container = appContainer()
    val vm = viewModel(key = "group-$groupId") {
        GroupDetailViewModel(
            groupId,
            container.groupRepository,
            container.leaderboardRepository,
            container.gameRepository,
            container.resultRepository,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.left) { if (state.left) onBack() }

    var editingGames by rememberSaveable { mutableStateOf(false) }
    var confirmingLeave by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }

    val detail = state.detail
    ScreenScaffold(title = detail?.name ?: "Group", onBack = onBack) { padding ->
        val error = state.error
        when {
            state.isLoading -> LoadingState(Modifier.padding(padding))
            error != null || detail == null ->
                ErrorState((error ?: GroupError.UNKNOWN).message(), onRetry = vm::refresh, modifier = Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                state.actionError?.let { e ->
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(e.message(), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                            TextButton(onClick = vm::dismissActionError) { Text("Dismiss") }
                        }
                    }
                }

                item { SectionTitle("Invite") }
                item {
                    ListItem(
                        supportingContent = { Text("Share this code with friends") },
                        trailingContent = {
                            Button(onClick = { shareInvite(context, detail.inviteCode) }) { Text("Share invite") }
                        },
                    ) { Text(detail.inviteCode, style = MaterialTheme.typography.titleLarge) }
                }

                item { SectionTitle("Today") }
                if (state.games.isEmpty()) {
                    item { Text("No games yet", modifier = Modifier.padding(horizontal = 16.dp)) }
                }
                items(state.games, key = { "game-${it.game.id}" }) { row ->
                    ListItem(
                        supportingContent = { Text(if (row.progress.done) "You're done" else "You haven't played") },
                        trailingContent = {
                            Text("${row.progress.membersDone}/${row.progress.membersTotal} done")
                        },
                    ) { Text(row.game.name) }
                }

                item { SectionTitle("Leaderboard") }
                if (state.board.isEmpty()) {
                    item { Text("No scores yet", modifier = Modifier.padding(horizontal = 16.dp)) }
                }
                items(state.board, key = { "board-${it.rank}" }) { entry ->
                    ListItem(
                        leadingContent = { Text("#${entry.rank}") },
                        supportingContent = { Text("${entry.streakDays}-day streak") },
                        trailingContent = { Text("${entry.points} pts") },
                    ) { Text(entry.displayName) }
                }

                item { SectionTitle("Members (${detail.members.size})") }
                items(detail.members, key = { "member-${it.userId}" }) { m ->
                    ListItem(
                        supportingContent = m.doneToday?.let { done ->
                            { Text("$done/${detail.gameIds.size} games today") }
                        },
                        trailingContent = { if (m.isCreator) Text("Creator") },
                    ) { Text(if (m.isMe) "${m.displayName} (you)" else m.displayName) }
                }

                item { HorizontalDivider(Modifier.padding(top = 8.dp)) }
                if (detail.createdByMe) {
                    item {
                        ListItem(
                            supportingContent = { Text("Show this group on the global board") },
                            trailingContent = {
                                Switch(
                                    checked = detail.isClan,
                                    onCheckedChange = vm::setClan,
                                    enabled = !state.isWorking,
                                )
                            },
                        ) { Text("Appear as a clan") }
                    }
                    item {
                        OutlinedButton(
                            onClick = { renaming = true },
                            enabled = !state.isWorking,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        ) { Text("Rename group") }
                    }
                    item {
                        OutlinedButton(
                            onClick = { editingGames = true },
                            enabled = !state.isWorking,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text("Edit games") }
                    }
                } else {
                    item {
                        OutlinedButton(
                            onClick = { confirmingLeave = true },
                            enabled = !state.isWorking,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text("Leave group") }
                    }
                }
                item { PlaceholderNote("group detail is unstyled until the design spec lands") }
            }
        }
    }

    if (editingGames && detail != null) {
        EditGamesDialog(
            catalog = state.catalog,
            initial = detail.gameIds.toSet(),
            onDismiss = { editingGames = false },
            onSave = { ids ->
                editingGames = false
                vm.setGames(ids)
            },
        )
    }
    if (renaming && detail != null) {
        RenameGroupDialog(
            currentName = detail.name,
            onDismiss = { renaming = false },
            onSave = { name ->
                renaming = false
                vm.rename(name)
            },
        )
    }
    if (confirmingLeave) {
        AlertDialog(
            onDismissRequest = { confirmingLeave = false },
            title = { Text("Leave ${detail?.name ?: "group"}?") },
            text = { Text("You can rejoin later with the invite code.") },
            confirmButton = {
                TextButton(onClick = { confirmingLeave = false; vm.leave() }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmingLeave = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun RenameGroupDialog(currentName: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename group") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_GROUP_NAME_LENGTH) },
                label = { Text("Group name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onSave(name) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditGamesDialog(
    catalog: List<Game>,
    initial: Set<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Games") },
        text = {
            LazyColumn {
                items(catalog, key = { it.id }) { game ->
                    ListItem(
                        leadingContent = { Checkbox(checked = game.id in selected, onCheckedChange = null) },
                        modifier = Modifier.clickable {
                            selected = if (game.id in selected) selected - game.id else selected + game.id
                        },
                    ) { Text(game.name) }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = { onSave(catalog.map { it.id }.filter { it in selected }) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun shareInvite(context: Context, code: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, inviteShareText(code, BuildConfig.API_BASE_URL))
    }
    context.startActivity(Intent.createChooser(send, "Share invite"))
}
