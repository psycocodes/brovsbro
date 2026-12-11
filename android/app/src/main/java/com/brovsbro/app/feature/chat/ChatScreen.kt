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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.model.MAX_CHAT_LENGTH
import com.brovsbro.app.ui.appContainer
import com.brovsbro.app.ui.components.EmptyState
import com.brovsbro.app.ui.components.ErrorState
import com.brovsbro.app.ui.components.LoadingState
import com.brovsbro.app.ui.components.PlaceholderNote
import com.brovsbro.app.ui.components.ScreenScaffold
import kotlinx.coroutines.delay

/**
 * Post-game chat. Locked until the player's result for this game is accepted today; [onPlayNow]
 * opens the game from the locked state.
 */
@Composable
fun ChatScreen(gameId: String, onBack: () -> Unit, onPlayNow: () -> Unit) {
    val container = appContainer()
    val vm = viewModel(key = "chat-$gameId") {
        ChatViewModel(
            gameId,
            container.chatRepository,
            container.groupRepository,
            container.gameRepository,
            container.resultRepository,
            container.authRepository,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()

    ScreenScaffold(title = state.gameName?.let { "$it chat" } ?: "Chat", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).navigationBarsPadding().imePadding()) {
            when {
                state.isLoading -> LoadingState()
                state.locked -> LockedView(onPlayNow)
                else -> {
                    ScopeBar(state, onScope = vm::selectScope, onGroup = vm::selectGroup)
                    PlaceholderNote("chat visuals (bubbles, spacing) wait for the design spec")
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val roomError = state.roomError
                        when {
                            roomError != null -> ErrorState(roomError.message(), onRetry = vm::retry)
                            state.isRoomLoading -> LoadingState()
                            state.messages.isEmpty() -> EmptyState(
                                title = "No messages yet",
                                message = "Spoilers are fine in here: everyone has finished today's puzzle.",
                            )
                            else -> MessageList(state, onLoadOlder = vm::loadOlder)
                        }
                    }
                    Composer(state, onChange = vm::onDraftChange, onSend = vm::send)
                }
            }
        }
    }
}

@Composable
private fun LockedView(onPlayNow: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Text(
                "Finish today's game to unlock chat",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onPlayNow) { Text("Play now") }
        }
    }
}

@Composable
private fun ScopeBar(
    state: ChatUiState,
    onScope: (ChatScope) -> Unit,
    onGroup: (String) -> Unit,
) {
    if (state.hasGroupTab) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.scope == ChatScope.GROUP,
                onClick = { onScope(ChatScope.GROUP) },
                label = { Text("Group") },
            )
            FilterChip(
                selected = state.scope == ChatScope.GLOBAL,
                onClick = { onScope(ChatScope.GLOBAL) },
                label = { Text("Global") },
            )
        }
    }
    if (state.scope == ChatScope.GROUP && state.groups.size > 1) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.groups, key = { it.id }) { group ->
                FilterChip(
                    selected = group.id == state.groupId,
                    onClick = { onGroup(group.id) },
                    label = { Text(group.name) },
                )
            }
        }
    }
}

@Composable
private fun MessageList(state: ChatUiState, onLoadOlder: () -> Unit) {
    val listState = rememberLazyListState()
    val messages = state.messages
    val headerCount = if (state.hasMore) 1 else 0
    val lastId = messages.lastOrNull()?.id
    // Newest at the bottom: jump there when the room opens and whenever a new last message lands.
    // Loading older pages changes neither, so the reader keeps their place.
    LaunchedEffect(lastId) {
        if (messages.isNotEmpty()) listState.scrollToItem(headerCount + messages.size - 1)
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        if (state.hasMore) {
            item(key = "older") {
                Column(
                    Modifier.fillMaxWidth().padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    when {
                        state.isLoadingOlder -> CircularProgressIndicator()
                        else -> TextButton(onClick = onLoadOlder) { Text("Load older") }
                    }
                    state.olderError?.let {
                        Text(it.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        items(messages, key = { it.id }) { message ->
            MessageRow(message, mine = message.userId == state.myUserId, now = now)
        }
    }
}

@Composable
private fun MessageRow(message: ChatMessage, mine: Boolean, now: Long) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = "${if (mine) "You" else message.displayName} · ${relativeTime(message.createdAtMillis, now)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Text(message.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun Composer(state: ChatUiState, onChange: (String) -> Unit, onSend: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        state.sendError?.let {
            Text(
                it.message(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                value = state.draft,
                onValueChange = onChange,
                placeholder = { Text("Message") },
                maxLines = 4,
                supportingText = { Text("${state.draft.length}/$MAX_CHAT_LENGTH") },
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSend, enabled = state.canSend, modifier = Modifier.padding(top = 8.dp)) {
                if (state.isSending) {
                    CircularProgressIndicator(Modifier.padding(4.dp))
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}
