package isel.pdm.droidmentor.adapters.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import isel.pdm.droidmentor.domain.chat.Author
import kotlinx.coroutines.flow.Flow
import java.net.URI

/**
 * Data access object for the messages of the saved chats. The messages of a chat are sorted by id,
 * i.e. oldest first (see [Message]).
 */
@Dao
abstract class MessageDao {

    /** The messages of the given chat, oldest first. Empty if the chat does not exist. */
    @Query("SELECT * FROM messages WHERE chat_id = :chatId ORDER BY id")
    abstract fun observeByChat(chatId: Long): Flow<List<Message>>

    /**
     * Inserts the given message. Fails if its chat does not exist.
     * @return The identifier of the inserted message.
     */
    @Insert
    abstract suspend fun insert(message: Message): Long

    /**
     * Changes the text and the image of the given message, if it is in the given chat and was
     * written by [author].
     * @return The number of changed messages (0 or 1).
     */
    @Query(
        """
        UPDATE messages SET text = :newText, image_uri = :newImageUri, sent_at = :sentAt
        WHERE id = :messageId AND chat_id = :chatId AND author = :author
        """
    )
    protected abstract suspend fun updateContent(
        chatId: Long,
        messageId: Long,
        author: Author,
        newText: String,
        newImageUri: URI?,
        sentAt: Long,
    ): Int

    /**
     * Changes the text of the given message, whatever its chat and author. Its time is kept.
     * @return The number of changed messages (0 or 1).
     */
    @Query("UPDATE messages SET text = :text WHERE id = :messageId")
    abstract suspend fun setText(messageId: Long, text: String): Int

    /**
     * Deletes the messages of the given chat that come after the given message.
     * @return The number of deleted messages.
     */
    @Query("DELETE FROM messages WHERE chat_id = :chatId AND id > :messageId")
    protected abstract suspend fun deleteAfter(chatId: Long, messageId: Long): Int

    /**
     * Changes the text and the image of the given user message and deletes every message after
     * it, atomically.
     * @param newImageUri The image of the edited message, or `null` if it has none.
     * @param sentAt When the message was sent again, in milliseconds since the epoch.
     * @return Whether the message was rewritten (false, with nothing changed, if it is not in the
     * given chat or was not written by the user).
     */
    @Transaction
    open suspend fun rewrite(
        chatId: Long,
        messageId: Long,
        newText: String,
        newImageUri: URI?,
        sentAt: Long,
    ): Boolean {
        if (updateContent(chatId, messageId, Author.USER, newText, newImageUri, sentAt) == 0) return false
        deleteAfter(chatId, messageId)
        return true
    }

    /**
     * Deletes the given message and every message after it. Deletes nothing if the message is not
     * in the given chat.
     * @return The number of deleted messages.
     */
    @Query(
        """
        DELETE FROM messages
        WHERE chat_id = :chatId AND id >= :messageId
          AND EXISTS (SELECT 1 FROM messages
                      WHERE id = :messageId AND chat_id = :chatId)
        """
    )
    abstract suspend fun deleteFrom(chatId: Long, messageId: Long): Int

    /**
     * The images attached to the saved messages, of every chat, each once. The local copies that
     * are not among them can be deleted.
     */
    @Query("SELECT DISTINCT image_uri FROM messages WHERE image_uri IS NOT NULL")
    abstract suspend fun referencedImageUris(): List<URI>
}
