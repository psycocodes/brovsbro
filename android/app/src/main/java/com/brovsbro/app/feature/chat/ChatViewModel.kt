package com.brovsbro.app.feature.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.brovsbro.app.data.model.ChatException
import com.brovsbro.app.data.model.ChatMessage
import com.brovsbro.app.data.model.ChatScope
import com.brovsbro.app.data.model.GroupSummary
import com.brovsbro.app.data.model.MAX_CHAT_LENGTH
import com.brovsbro.app.data.repository.AuthRepository
import com.brovsbro.app.data.repository.ChatRepository
import com.brovsbro.app.data.repository.GameRepository
import com.brovsbro.app.data.repository.GroupRepository
import com.brovsbro.app.data.repository.ResultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatUiState(
    /** True until the game name and my groups are known. */
    val isLoading: Boolean = true,
    val gameName: String? = null,
    val myUserId: String? = null,
    /** No accepted result for this game today (or the backend said `CHAT_LOCKED`). */
    val locked: Boolean = false,
    /** My groups that play this game. The Group tab is hidden when this is empty. */
    val groups: List<GroupSummary> = emptyList(),
    val scope: ChatScope = ChatScope.GLOBAL,
    /** The group chosen in the picker; only used while [scope] is [ChatScope.GROUP]. */
    val groupId: String? = null,
    /** Waiting for the first emission of the current room. */
    val isRoomLoading: Boolean = false,
    /** Oldest first, newest at the bottom. */
    val messages: List<ChatMessage> = emptyList(),
    /** Unknown until a [loadOlder] page says otherwise, so "Load older" shows initially. */
    val hasMore: Boolean = true,
    val isLoadingOlder: Boolean = false,
    val olderError: ChatError? = null,
    /** The room itself could not be opened (not a lock); the screen offers Retry. */
    val roomError: ChatError? = null,
    val draft: String = "",
    val isSending: Boolean = false,
    val sendError: ChatError? = null,
) {
    val hasGroupTab: Boolean get() = groups.isNotEmpty()
    val canSend: Boolean get() = !locked && draft.isNotBlank() && !isSending
}

/**
 * Post-game chat for one game. The room (scope + group) is the current selection; whenever the
 * selection or the unlock state ([ResultRepository.completedToday]) changes, the previous room is
 * dropped and the new one opened. Nothing is subscribed while locked.
 */
class ChatViewModel(
    private val gameId: String,
    private val chat: ChatRepository,
    private val groups: GroupRepository,
    games: GameRepository,
    results: ResultRepository,
    auth: AuthRepository,
) : ViewModel() {
    private data class Selection(val scope: ChatScope, val groupId: String?, val attempt: Int = 0)

    private val _state = MutableStateFlow(ChatUiState(myUserId = auth.session.value?.user?.id))
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private val selection = MutableStateFlow<Selection?>(null)

    // Message sources for the current room, merged by [publish]. All touched on the main thread.
    private var older: List<ChatMessage> = emptyList() // oldest first
    private var live: List<ChatMessage> = emptyList()
    private var sent: List<ChatMessage> = emptyList()
    private var cursor: String? = null
    private var olderJob: Job? = null

    init {
        viewModelScope.launch { setup(games) }
        viewModelScope.launch {
            combine(
                selection.filterNotNull(),
                results.completedToday.map { gameId in it }.distinctUntilChanged(),
            ) { sel, unlocked -> sel to unlocked }
                .collectLatest { (sel, unlocked) -> enterRoom(sel, unlocked) }
        }
    }

    private suspend fun setup(games: GameRepository) {
        val name = chatCall { games.game(gameId)?.name }.getOrNull()
        // If groups can't be loaded the user still gets the global room.
        val mine = chatCall { groups.myGroups() }.getOrDefault(emptyList()).filter { gameId in it.gameIds }
        val scope = if (mine.isEmpty()) ChatScope.GLOBAL else ChatScope.GROUP
        val groupId = mine.firstOrNull()?.id
        _state.update {
            it.copy(isLoading = false, gameName = name, groups = mine, scope = scope, groupId = groupId)
        }
        selection.value = Selection(scope, groupId.takeIf { scope == ChatScope.GROUP })
    }

    private suspend fun enterRoom(sel: Selection, unlocked: Boolean) {
        olderJob?.cancel()
        older = emptyList()
        live = emptyList()
        sent = emptyList()
        cursor = null
        _state.update {
            it.copy(
                locked = !unlocked,
                messages = emptyList(),
                hasMore = true,
                isLoadingOlder = false,
                olderError = null,
                roomError = null,
                sendError = null,
                isRoomLoading = unlocked,
            )
        }
        if (!unlocked) return
        try {
            chat.messages(gameId, sel.scope, sel.groupId).collect { list ->
                live = list
                publish()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ChatException.Locked) {
                _state.update { it.copy(locked = true, isRoomLoading = false) }
            } else {
                _state.update { it.copy(roomError = e.toChatError(), isRoomLoading = false) }
            }
        }
    }

    /** Older pages + the live window + messages I just sent, de-duplicated by id. */
    private fun publish() {
        val seen = HashSet<String>()
        val merged = (older + live + sent).filter { seen.add(it.id) }
        _state.update { it.copy(messages = merged, isRoomLoading = false) }
    }

    fun selectScope(scope: ChatScope) {
        val s = _state.value
        if (scope == ChatScope.GROUP && s.groups.isEmpty()) return
        if (scope == s.scope) return
        _state.update { it.copy(scope = scope) }
        selection.value = Selection(scope, groupId = if (scope == ChatScope.GROUP) s.groupId else null)
    }

    fun selectGroup(groupId: String) {
        val s = _state.value
        if (s.groups.none { it.id == groupId }) return
        _state.update { it.copy(scope = ChatScope.GROUP, groupId = groupId) }
        selection.value = Selection(ChatScope.GROUP, groupId)
    }

    /** Re-opens the current room after a [ChatUiState.roomError]. */
    fun retry() {
        selection.update { it?.copy(attempt = it.attempt + 1) }
    }

    fun onDraftChange(text: String) {
        _state.update { it.copy(draft = text.take(MAX_CHAT_LENGTH), sendError = null) }
    }

    fun send() {
        val s = _state.value
        val sel = selection.value ?: return
        val text = s.draft.trim()
        if (text.isEmpty() || s.isSending || s.locked) return
        _state.update { it.copy(isSending = true, sendError = null) }
        viewModelScope.launch {
            chatCall { chat.send(gameId, sel.scope, sel.groupId, text) }
                .onSuccess { message ->
                    // The room feed normally echoes it too; the merge de-duplicates by id.
                    if (selection.value == sel) {
                        sent = sent + message
                        publish()
                    }
                    _state.update { it.copy(isSending = false, draft = if (it.draft.trim() == text) "" else it.draft) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(isSending = false, sendError = e.toChatError(), locked = it.locked || e is ChatException.Locked)
                    }
                }
        }
    }

    fun dismissSendError() {
        _state.update { it.copy(sendError = null) }
    }

    fun loadOlder() {
        val s = _state.value
        val sel = selection.value ?: return
        if (s.locked || s.isRoomLoading || s.isLoadingOlder || !s.hasMore) return
        _state.update { it.copy(isLoadingOlder = true, olderError = null) }
        olderJob = viewModelScope.launch {
            chatCall { chat.loadOlder(gameId, sel.scope, sel.groupId, cursor) }
                .onSuccess { page ->
                    older = page.messages.reversed() + older
                    cursor = page.nextBefore
                    publish()
                    _state.update { it.copy(isLoadingOlder = false, hasMore = page.nextBefore != null) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(
                            isLoadingOlder = false,
                            olderError = e.toChatError(),
                            locked = it.locked || e is ChatException.Locked,
                        )
                    }
                }
        }
    }
}
