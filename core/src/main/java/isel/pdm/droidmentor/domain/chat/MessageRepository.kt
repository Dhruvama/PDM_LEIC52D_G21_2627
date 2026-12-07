package isel.pdm.droidmentor.domain.chat

import isel.pdm.droidmentor.domain.PersistenceException
import kotlinx.coroutines.flow.Flow
import java.net.URI

/**
 * Contract for repositories that keep the messages of each saved chat.
 *
 * Storage failures surface only as [PersistenceException]: thrown by the suspend functions
 * (all of them `@throws PersistenceException`) and emitted as the error of [messages].
 */
interface MessageRepository {

    /**
     * The messages of the chat with the given [chatId], oldest first.
     * Emits again whenever they change. Emits an empty list if the chat does not exist.
     * Fails with a [PersistenceException] if the messages cannot be read.
     */
    fun messages(chatId: Long): Flow<List<ChatMessage>>

    /**
     * Saves a new message at the end of the chat with the given [chatId].
     *
     * @param author Who wrote the message.
     * @param text The message body.
     * @param imageUri Image attached to the message, or `null` if there is none.
     * @return The id of the saved message.
     * @throws PersistenceException If the message cannot be saved.
     */
    suspend fun add(chatId: Long, author: Author, text: String, imageUri: URI? = null): Long

    /**
     * Replaces the text and the image of the user message with the given [messageId] with
     * [newText] and [newImageUri], and deletes every message after it in the chat with the given
     * [chatId], all at once: either both happen or neither does. The message keeps its id and
     * author. Used to rewrite the chat from an edited user message.
     *
     * @param newImageUri The image attached to the edited message, or `null` to remove it.
     * @return `true` if the message was rewritten; `false`, with nothing changed, if it does not
     * exist in that chat or was not written by [Author.USER].
     * @throws PersistenceException If the chat cannot be rewritten; nothing is changed.
     */
    suspend fun rewrite(chatId: Long, messageId: Long, newText: String, newImageUri: URI?): Boolean

    /**
     * Deletes the message with the given [messageId] and every message after it in the chat
     * with the given [chatId]. Used to regenerate a mentor reply: the reply is deleted
     * and the chat is sent again.
     * Does nothing if the message does not exist in that chat.
     * @throws PersistenceException If the messages cannot be deleted.
     */
    suspend fun deleteFrom(chatId: Long, messageId: Long)

    /**
     * Replaces the text of the message with the given [messageId] with [text]. The message keeps
     * its id, author, image and time, and its place in the chat; nothing else changes.
     * Used to save the mentor's reply as it arrives, a piece at a time.
     * Does nothing if the message does not exist.
     *
     * @param messageId Id of the message to change.
     * @param text The whole new text of the message (not only the part that is new).
     * @throws PersistenceException If the message cannot be changed.
     */
    suspend fun updateMessage(messageId: Long, text: String)
}
