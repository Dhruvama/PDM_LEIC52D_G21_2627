package isel.pdm.droidmentor.screens.chathistory

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.matches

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
     * @property chats Every saved chat, most recent first. Never empty.
     * @property searchQuery Text currently typed in the search field.
     */
    data class Loaded(
        val chats: List<ChatSummary>,
        val searchQuery: String = "",
    ) : ChatHistoryScreenState() {

        /** The chats that match [searchQuery] (all of them if it is blank). */
        val visibleChats: List<ChatSummary> = chats.filter { it.matches(searchQuery) }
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
