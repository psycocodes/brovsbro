package com.brovsbro.app.feature.leaderboard

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.brovsbro.app.data.model.LeaderboardEntry
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

private val tabTitles = listOf("Players", "Clans")

@Composable
fun LeaderboardScreen() {
    val repo = appContainer().leaderboardRepository
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val entries by produceState(initialValue = emptyList<LeaderboardEntry>(), selected) {
        value = if (selected == 0) repo.globalPlayers() else repo.clans()
    }

    ScreenScaffold(title = "Leaderboard") { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = selected) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(selected = selected == index, onClick = { selected = index }, text = { Text(title) })
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                item { PlaceholderNote("scores and streaks come from the backend engine") }
                items(entries, key = { it.rank }) { entry ->
                    ListItem(
                        leadingContent = { Text("#${entry.rank}") },
                        headlineContent = { Text(entry.displayName) },
                        supportingContent = { Text("${entry.streakDays}-day streak") },
                        trailingContent = { Text("${entry.points} pts") },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}
