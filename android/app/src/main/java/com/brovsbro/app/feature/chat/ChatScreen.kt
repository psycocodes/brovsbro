package com.brovsbro.app.feature.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold

/** Post-game chat. Locked until the player's result for this game is captured. */
@Composable
fun ChatScreen(gameId: String, onBack: () -> Unit) {
    val completed by appContainer().resultRepository.completedToday.collectAsStateWithLifecycle()
    val unlocked = gameId in completed
    var globalScope by rememberSaveable { mutableStateOf(false) }

    ScreenScaffold(title = "Chat", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().imePadding()) {
            if (!unlocked) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Lock, contentDescription = null)
                        Text("Finish today's game to unlock chat", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                return@Column
            }
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !globalScope, onClick = { globalScope = false }, label = { Text("Group") })
                FilterChip(selected = globalScope, onClick = { globalScope = true }, label = { Text("Global") })
            }
            PlaceholderNote("messages come from the backend chat service (spoilers allowed: everyone here finished)")
            Box(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = "",
                    onValueChange = {},
                    enabled = false,
                    placeholder = { Text("Message") },
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {}, enabled = false) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}
