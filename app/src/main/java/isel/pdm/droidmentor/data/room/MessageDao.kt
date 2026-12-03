package isel.pdm.droidmentor.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import isel.pdm.droidmentor.domain.chat.Author
import kotlinx.coroutines.flow.Flow

/**
 * Data access object for the messages of the saved chats. The messages of a chat are sorted by id,
 * i.e. oldest first (see [Message]).
 */
@Dao
abstract class MessageDao {

    /** The messages of the given chat, oldest first. Empty if the chat does not exist. */
    @Query("SELECT * FROM messages WHERE conversation_id = :conversationId ORDER BY id")
    abstract fun observeByConversation(conversationId: Long): Flow<List<Message>>

    /**
     * Inserts the given message. Fails if its chat does not exist.
     * @return The identifier of the inserted message.
     */
    @Insert
    abstract suspend fun insert(message: Message): Long

    /**
     * Changes the text of the given message, if it is in the given chat and was written by [author].
     * @return The number of changed messages (0 or 1).
     */
    @Query(
        """
        UPDATE messages SET text = :newText, sent_at = :sentAt
        WHERE id = :messageId AND conversation_id = :conversationId AND author = :author
        """
    )
    protected abstract suspend fun updateText(
        conversationId: Long,
        messageId: Long,
        author: Author,
        newText: String,
        sentAt: Long,
    ): Int

    /**
     * Deletes the messages of the given chat that come after the given message.
     * @return The number of deleted messages.
     */
    @Query("DELETE FROM messages WHERE conversation_id = :conversationId AND id > :messageId")
    protected abstract suspend fun deleteAfter(conversationId: Long, messageId: Long): Int

    /**
     * Changes the text of the given user message and deletes every message after it, atomically.
     * @param sentAt When the message was sent again, in milliseconds since the epoch.
     * @return Whether the message was rewritten (false, with nothing changed, if it is not in the
     * given chat or was not written by the user).
     */
    @Transaction
    open suspend fun rewrite(
        conversationId: Long,
        messageId: Long,
        newText: String,
        sentAt: Long,
    ): Boolean {
        if (updateText(conversationId, messageId, Author.USER, newText, sentAt) == 0) return false
        deleteAfter(conversationId, messageId)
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
        WHERE conversation_id = :conversationId AND id >= :messageId
          AND EXISTS (SELECT 1 FROM messages
                      WHERE id = :messageId AND conversation_id = :conversationId)
        """
    )
    abstract suspend fun deleteFrom(conversationId: Long, messageId: Long): Int
}
