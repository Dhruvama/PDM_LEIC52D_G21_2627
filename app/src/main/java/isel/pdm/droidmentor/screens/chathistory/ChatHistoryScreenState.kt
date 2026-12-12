package isel.pdm.droidmentor.screens.chathistory

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary

/**
 * Everything the Chat History screen displays, held by [ChatHistoryScreenViewModel].
 * Each subclass is one situation the screen can be in.
 */
sealed class ChatHistoryScreenState {

    /** The saved chats are being loaded. */
    data object Loading : ChatHistoryScreenState()

    /** There are no saved chats. */
    data object Empty : ChatHistoryScreenState()

    /**
     * There are saved chats.
     *
     * @property chats The saved chats that match [searchQuery] (every one if it is blank), most
     * recent first. Only empty while searching, when none match.
     * @property searchQuery The query [chats] were searched with; blank if there is no search. It
     * may lag behind the text in the search field, which only reaches the view model once the
     * user pauses typing.
     */
    data class Loaded(
        val chats: List<ChatSummary>,
        val searchQuery: String = "",
    ) : ChatHistoryScreenState() {
        init {
            require(chats.isNotEmpty() || searchQuery.isNotBlank()) {
                "Without a search, there must be chats: no chats is the Empty state"
            }
        }
    }

    /**
     * The saved chats could not be loaded.
     * @property error The error that occurred.
     */
    data class Error(val error: PersistenceException) : ChatHistoryScreenState()
}

/**
 * A chat that could not be deleted, to be reported to the user: the chat shows up in the list
 * again, so the failure would otherwise go unnoticed.
 *
 * @property chat The chat that could not be deleted.
 * @property error The error that occurred.
 */
data class DeleteChatFailure(val chat: ChatSummary, val error: PersistenceException)
