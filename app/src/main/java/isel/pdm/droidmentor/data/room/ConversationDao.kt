package isel.pdm.droidmentor.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Selects the columns of [ChatSummaryRow]. The last message is the one with the highest id (see
 * [Message]). A chat with no messages yet is also included: it has an empty last message, and was
 * last updated when it was created.
 */
private const val SELECT_SUMMARIES = """
    SELECT c.id, c.title,
           COALESCE(latest.text, '') AS last_message,
           COALESCE(latest.sent_at, c.created_at) AS last_updated,
           (SELECT COUNT(*) FROM messages m WHERE m.conversation_id = c.id) AS message_count
    FROM conversations c
    LEFT JOIN messages latest
           ON latest.id = (SELECT MAX(m.id) FROM messages m WHERE m.conversation_id = c.id)
"""

/** Most recently updated first. Chats updated at the same instant are sorted by creation. */
private const val MOST_RECENT_FIRST = "ORDER BY last_updated DESC, c.id DESC"

/**
 * Data access object for the saved chats. Listings are sorted by last update, most recent first.
 */
@Dao
abstract class ConversationDao {

    /** Every chat. Emits again whenever the chats or their messages change. */
    @Query("$SELECT_SUMMARIES $MOST_RECENT_FIRST")
    abstract fun observeAll(): Flow<List<ChatSummaryRow>>

    /**
     * The chats whose title or any message contains the given text (see [search]).
     * @param text The text to look for. Matched with LIKE, so its wildcards must be escaped with a
     * backslash.
     */
    @Query(
        """
        $SELECT_SUMMARIES
        WHERE c.title LIKE '%' || :text || '%' ESCAPE '\'
           OR EXISTS (SELECT 1 FROM messages m
                      WHERE m.conversation_id = c.id
                        AND m.text LIKE '%' || :text || '%' ESCAPE '\')
        $MOST_RECENT_FIRST
        """
    )
    protected abstract fun searchEscaped(text: String): Flow<List<ChatSummaryRow>>

    /**
     * The chats whose title or any message contains the given text, taken literally. A blank text
     * matches every chat. Emits again whenever the chats or their messages change.
     *
     * Case is ignored only for ASCII letters, as SQLite's LIKE does: "room" finds "Room", but
     * "água" does not find "Água".
     */
    open fun search(text: String): Flow<List<ChatSummaryRow>> {
        val trimmed = text.trim()
        return if (trimmed.isEmpty()) observeAll() else searchEscaped(trimmed.escapeLikeWildcards())
    }

    /**
     * Inserts the given chat.
     * @return The identifier of the inserted chat.
     */
    @Insert
    abstract suspend fun insert(conversation: Conversation): Long

    /**
     * Deletes the given chat, along with its messages (CASCADE).
     * @return The number of deleted chats (0 or 1).
     */
    @Query("DELETE FROM conversations WHERE id = :id")
    abstract suspend fun delete(id: Long): Int
}

/**
 * Escapes the LIKE wildcards (% and _) and the escape character itself, so that the string is
 * matched literally.
 */
private fun String.escapeLikeWildcards(): String =
    replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
