package isel.pdm.droidmentor.screens.activechat

import android.net.Uri
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.chat.images.ImageUnavailableException

/** What the chat is doing. Mutually exclusive, like PuzzleScreenState in the course example. */
sealed class ChatStatus {
    /** Nothing pending: the user can send a message. */
    data object Idle : ChatStatus()

    /** A message was sent and the mentor's reply is pending. */
    data object Waiting : ChatStatus()

    /** What [ActiveChatScreenViewModel.retry] repeats after a failure. */
    sealed interface RetryAction {
        /** Reading the messages failed: read them again. */
        data object ReloadMessages : RetryAction

        /** The user message is saved but the reply failed: ask for the reply again. */
        data object RequestReply : RetryAction

        /** The message could not be saved and is back in the composer: send it again. */
        data object ResendComposer : RetryAction

        /** The old reply could not be deleted: regenerate the reply with [messageId] again. */
        data class Regenerate(val messageId: Long) : RetryAction
    }

    /**
     * The last operation failed. Like the course example's error states, each case keeps the
     * domain exception that caused it, and the screen chooses the message from it.
     *
     * @property error The exception that caused the failure.
     * @property retry What retrying repeats.
     */
    sealed class Failed : ChatStatus() {
        abstract val error: Exception
        abstract val retry: RetryAction

        /** The mentor could not be asked for a reply, or the reply failed, with [error]. */
        data class Service(override val error: RemoteServiceException, override val retry: RetryAction) : Failed()

        /** The messages could not be read, saved or deleted, with [error]. */
        data class Storage(override val error: PersistenceException, override val retry: RetryAction) : Failed()

        /** The attached image could not be copied, with [error]. */
        data class Image(override val error: ImageUnavailableException, override val retry: RetryAction) : Failed()
    }
}

/**
 * Everything the Active Chat screen displays, held by [ActiveChatScreenViewModel].
 *
 * [status] says what the chat is doing, and only one of those can happen at a time
 * (idle, waiting for a reply, or failed). [isOffline] is kept apart because it is independent
 * of the status: the network can drop in any of them.
 *
 * @property chatTitle Title of the current chat, shown in the top bar. `null` means a new chat
 * without a title; the screen then shows a "New chat" string.
 * @property messages Messages of the chat, in the order they are displayed. The mentor's reply
 * that is still being shown gradually has only the text already shown.
 * @property streamingMessageId Id of the mentor's reply that is still being shown gradually (and
 * may still be arriving), or `null` if there is none. It is always one of [messages].
 * @property inputText Text currently typed in the composer.
 * @property attachedImage Image attached in the composer and not yet sent, or `null` if there is none.
 * @property status What the chat is doing: idle, waiting for the mentor's reply, or failed.
 * @property isOffline `true` when there is no network connection. Independent of [status]:
 * the network can drop in any status.
 * @property editingMessageId Id of the user message being edited. Messages after it will be
 * replaced when the edit is sent. `null` = not editing. While editing, [inputText] and
 * [attachedImage] hold the edited message's text and image.
 * @property isLoadingMessages `true` while the messages of a saved chat are first being read.
 * The screen then shows neither the messages nor the welcome of a new chat, which would only
 * flash before the messages arrive.
 */
data class ActiveChatScreenState(
    val chatTitle: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val streamingMessageId: Long? = null,
    val inputText: String = "",
    val attachedImage: Uri? = null,
    val status: ChatStatus = ChatStatus.Idle,
    val isOffline: Boolean = false,
    val editingMessageId: Long? = null,
    val isLoadingMessages: Boolean = false,
) {
    /** `true` while the user is editing one of their messages (see [editingMessageId]). */
    val isEditing: Boolean
        get() = editingMessageId != null

    /**
     * Whether the user can send right now: the chat is idle, the device is online,
     * and there is some text or an attached image to send.
     * The same rule applies when sending an edited message.
     */
    val canSend: Boolean
        get() = status is ChatStatus.Idle && !isOffline && (inputText.isNotBlank() || attachedImage != null)
}