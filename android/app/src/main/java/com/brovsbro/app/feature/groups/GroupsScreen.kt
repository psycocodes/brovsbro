package com.brovsbro.app.feature.groups

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

@Composable
fun GroupsScreen() {
    val repo = appContainer().groupRepository
    val groups by produceState(initialValue = emptyList<GroupSummary>(), repo) { value = repo.myGroups() }

    ScreenScaffold(title = "Groups") { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { PlaceholderNote("create/join group, member list, group leaderboard") }
            items(groups, key = { it.id }) { group ->
                ListItem(
                    headlineContent = { Text(group.name) },
                    supportingContent = { Text("${group.memberCount} members · ${group.gameIds.size} games") },
                    trailingContent = { if (group.isClan) Text("Clan") },
                )
                HorizontalDivider()
            }
        }
    }
}
