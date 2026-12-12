package isel.pdm.droidmentor.screens.chathistory

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenState.Empty
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenState.Error
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenState.Loaded
import isel.pdm.droidmentor.screens.chathistory.ChatHistoryScreenState.Loading
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The view model for the Chat History screen. It is responsible for managing the state of the
 * screen and for interacting with the [ChatRepository].
 *
 * The screen lists the saved chats, which follow every change in the repository (including chats
 * created in other screens), and supports searching and deleting them. The search query is
 * preserved in the [SavedStateHandle], so that it is restored if the process is killed while the
 * screen is in the background.
 *
 * Reading the chats is modelled as a flow of requests, each one producing the flow of its
 * outcomes: a retry replaces the failed observation with a new one. It is an observation, so it
 * only happens while the [state] is being collected.
 *
 * Deleting a chat only hides it at first, so it can be undone while the snackbar is showing. The
 * deletion becomes final in [onUndoExpired], when another chat is deleted, or when the view model
 * is cleared. Final deletions must complete regardless of the UI, so they run in the
 * [applicationScope], which outlives the view model.
 *
 * @param repository The repository of the saved chats.
 * @param savedStateHandle The handle used to preserve the search query.
 * @param applicationScope The scope where final deletions run (e.g. the application's). Unlike
 * [viewModelScope], it is not cancelled when the view model is cleared.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatHistoryScreenViewModel(
    private val repository: ChatRepository,
    private val savedStateHandle: SavedStateHandle,
    private val applicationScope: CoroutineScope,
) : ViewModel() {

    /**
     * The outcome of reading the saved chats.
     */
    private sealed interface ChatsRead {
        data object Reading : ChatsRead
        /** The chats that match [query], as listed by [ChatRepository.search]. */
        data class Read(val chats: List<ChatSummary>, val query: String) : ChatsRead
        data class Failed(val error: PersistenceException) : ChatsRead
    }

    /**
     * What causes the chats to be read: the start of their observation, whether the first or a
     * restart (e.g. when the app returns from the background), or the user retrying after reading
     * them failed.
     */
    private enum class Trigger { Start, Retry }

    /**
     * The triggers of the reading of the chats. Not replayed, so that restarting the observation
     * is not taken for a retry.
     */
    private val chatsReadTriggers = MutableSharedFlow<Trigger>(extraBufferCapacity = 1)

    /**
     * Ids of the chats whose deletion became final (see [commitDelete]), hidden so they don't flash
     * back while the repository deletes them. They stay here afterward, which is harmless, as ids
     * are never reused. If the deletion fails, the id is removed and the chat shows up again.
     */
    private val _deletingIds = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * The search query, as last given by the screen (already debounced there), preserved in the
     * [SavedStateHandle]. Blank means no search.
     */
    private val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(SEARCH_QUERY_KEY, "")

    /**
     * The saved chats that match the [searchQuery], most recent first. The search is done by the
     * repository, which looks in every message of each chat (see [ChatRepository.search]).
     *
     * When the query changes, the chats of the previous one are kept until those of the new one
     * are read, so the list does not go through loading while the user types.
     */
    private val chats: Flow<ChatsRead> = chatsReadTriggers
        .onStart { emit(Trigger.Start) }
        .flatMapLatest { trigger ->
            searchQuery
                .flatMapLatest { query -> search(query) }
                // On start, the chats are already being read, or keep their last outcome if
                // observation is being restarted
                .onStart { if (trigger == Trigger.Retry) emit(ChatsRead.Reading) }
                .catch { error ->
                    if (error is PersistenceException) emit(ChatsRead.Failed(error)) else throw error
                }
        }

    /** The chats that match [query], following every change in the repository. */
    private fun search(query: String): Flow<ChatsRead> =
        repository.search(query).map { ChatsRead.Read(it, query) }

    private val _undoableChat = MutableStateFlow<ChatSummary?>(null)

    /**
     * The chat whose deletion can still be undone (the snackbar is showing), or null if there is
     * none. It is hidden from the list, but only deleted once the deletion becomes final.
     */
    val undoableChat: StateFlow<ChatSummary?> = _undoableChat.asStateFlow()

    /** The delete failures to be reported to the user, in the order they occurred. */
    private val _deleteFailures = MutableStateFlow<List<DeleteChatFailure>>(emptyList())

    /**
     * The state of the screen. The chats are only observed while the state is being collected,
     * and for [STOP_TIMEOUT] afterward, so that observation is not restarted on configuration
     * changes.
     */
    val state: StateFlow<ChatHistoryScreenState> =
        combine(chats, _undoableChat, _deletingIds) { chats, undoable, deleting ->
            when (chats) {
                is ChatsRead.Reading -> Loading
                is ChatsRead.Failed -> Error(chats.error)
                is ChatsRead.Read -> {
                    val shown = chats.chats.filterNot { isBeingDeleted(it.id, undoable, deleting) }
                    // Without a search, no chats means there are none; with one, that none match
                    if (shown.isEmpty() && chats.query.isBlank()) Empty else Loaded(shown, chats.query)
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT.inWholeMilliseconds),
            initialValue = Loading
        )

    /**
     * The delete failure to be reported to the user, if any. Once it has been reported, the view
     * model must be notified through [onDeleteFailureShown], so that the next one (if any) is
     * published.
     */
    val deleteFailure: StateFlow<DeleteChatFailure?> = _deleteFailures
        .map { it.firstOrNull() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT.inWholeMilliseconds),
            initialValue = null
        )

    /**
     * Whether the chat with [id] is hidden because it is being deleted: either its deletion can
     * still be undone ([undoable]), or it was confirmed and the repository still lists it
     * ([deleting]).
     */
    private fun isBeingDeleted(id: Long, undoable: ChatSummary?, deleting: Set<Long>): Boolean =
        id == undoable?.id || id in deleting

    /**
     * Implementation of the state transitions that result from the user retrying after a failure.
     * In [Error], the chats are read again, moving to [Loading]. Otherwise, no action is taken.
     * It relies on [state] being collected, which is the case when invoked from the UI.
     */
    fun onRetry() {
        if (state.value is Error)
            chatsReadTriggers.tryEmit(Trigger.Retry)
    }

    /**
     * Implementation of the state transitions that result from the user changing the search
     * query. The screen stays in [Loaded] with the chats of the previous query until those that
     * match the new one are read. The screen debounces the typing, so this is called once the
     * user pauses, not on every key. If the current state is not [Loaded], no action is taken.
     * It relies on [state] being collected, which is the case when invoked from the UI.
     * @param query The new query; blank to stop searching.
     */
    fun onSearchQueryChange(query: String) {
        if (state.value !is Loaded)
            return
        savedStateHandle[SEARCH_QUERY_KEY] = query
    }

    /**
     * Implementation of the state transitions that result from the user confirming the deletion
     * of a chat: it is hidden from the list, and the deletion can be undone through [onUndoDelete]
     * until it becomes final. Only one deletion can be undone at a time, so the previous one, if
     * any, becomes final.
     * If the chat is already being deleted (e.g. a double tap), the current state is not [Loaded],
     * or the chat is not listed, no action is taken. It relies on [state] being collected, which
     * is the case when invoked from the UI.
     * @param chat The chat to delete.
     */
    fun onDeleteChat(chat: ChatSummary) {
        // Checked against the sources, since the published state may not reflect them yet
        if (isBeingDeleted(chat.id, _undoableChat.value, _deletingIds.value))
            return
        val state = state.value
        if (state !is Loaded || state.chats.none { it.id == chat.id })
            return
        commitDelete()
        _undoableChat.value = chat
    }

    /**
     * Implementation of the state transition that results from the user undoing the deletion of
     * [chat]: it shows up again, in the place it never left. If [chat] is not the one whose
     * deletion can be undone (e.g. a late result from the snackbar of a previous deletion, which
     * is already final), no action is taken.
     * @param chat The chat whose deletion the user undid.
     */
    fun onUndoDelete(chat: ChatSummary) {
        if (_undoableChat.value?.id != chat.id)
            return
        _undoableChat.value = null
    }

    /**
     * Implementation of the state transition that results from the time to undo the deletion of
     * [chat] running out (the snackbar went away): the deletion becomes final.
     * @param chat The chat whose snackbar went away.
     */
    fun onUndoExpired(chat: ChatSummary) {
        if (_undoableChat.value?.id != chat.id)
            return
        commitDelete()
    }

    /**
     * Makes the deletion of [undoableChat] final: it can no longer be undone. The chat stays
     * hidden while it is being deleted. If it cannot be deleted, it shows up again and the
     * failure is published in [deleteFailure]. The deletion runs in the [applicationScope], so it
     * completes even if the view model is cleared meanwhile (e.g. from [onCleared], when
     * [viewModelScope] is already cancelled).
     */
    private fun commitDelete() {
        val chat = _undoableChat.value ?: return
        _undoableChat.value = null
        _deletingIds.update { it + chat.id }

        applicationScope.launch {
            try {
                repository.delete(chat.id)
            } catch (e: PersistenceException) {
                _deletingIds.update { it - chat.id }
                _deleteFailures.update { it + DeleteChatFailure(chat, e) }
            }
        }
    }

    /**
     * Implementation of the state transition that results from the current [deleteFailure] having
     * been shown to the user. The next one, if any, is published.
     */
    fun onDeleteFailureShown() {
        _deleteFailures.update { it.drop(1) }
    }

    override fun onCleared() {
        // Leaving the screen while the snackbar is showing also makes the deletion final
        commitDelete()
    }

    companion object {
        /**
         * The key used to preserve the search query in the [SavedStateHandle].
         */
        const val SEARCH_QUERY_KEY = "searchQuery"

        /**
         * How long the sources of the published states keep being observed after the last
         * collector stops, so that observation survives configuration changes (e.g. rotation).
         */
        val STOP_TIMEOUT: Duration = 5.seconds

        /**
         * Factory for creating instances of [ChatHistoryScreenViewModel].
         * @param chatRepository the saved chats to list, search and delete.
         * @param applicationScope scope that outlives the screen, used for deletions.
         */
        fun factory(
            chatRepository: ChatRepository,
            applicationScope: CoroutineScope,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    ChatHistoryScreenViewModel(
                        chatRepository,
                        createSavedStateHandle(),
                        applicationScope,
                    )
                }
            }
    }
}
