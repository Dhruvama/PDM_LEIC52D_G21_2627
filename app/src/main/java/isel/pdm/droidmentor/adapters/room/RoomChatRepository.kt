package isel.pdm.droidmentor.adapters.room

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Maximum length of a chat title taken from its first message. */
private const val TITLE_MAX_LENGTH = 30

/**
 * A [ChatRepository] that stores the chats in a Room database.
 *
 * Creating a chat does not save its first message, which is only used for the title: it must be
 * added through the [RoomMessageRepository]. Until then, the chat is listed without messages.
 *
 * As required by the contract, errors are translated into [PersistenceException]s (see [translate]).
 *
 * @param dao The data access object of the chats.
 * @param now Gives the current time, in milliseconds since the epoch. Replaced in tests.
 */
class RoomChatRepository(
    private val dao: ChatDao,
    private val now: () -> Long = System::currentTimeMillis,
) : ChatRepository {

    override val chats: Flow<List<ChatSummary>> = dao.observeAll()
        .map { rows -> rows.map { it.toChatSummary() } }
        .distinctUntilChanged()
        .catch { error -> throw translate(error, errorMessage = "Failed to read chats") }

    /**
     * Looks in the title and in every message of each chat, not only in the last one. Case is
     * ignored only for ASCII letters, as SQLite's LIKE does (see [ChatDao.search]).
     */
    override fun search(query: String): Flow<List<ChatSummary>> = dao.search(query)
        .map { rows -> rows.map { it.toChatSummary() } }
        .distinctUntilChanged()
        .catch { error -> throw translate(error, errorMessage = "Failed to search chats") }

    /** A blank [firstMessage] (e.g. only an image was sent) creates a chat without title. */
    override suspend fun create(firstMessage: String): Long =
        translatingErrors(errorMessage = "Failed to create chat") {
            val title = firstMessage.trim().take(TITLE_MAX_LENGTH).ifEmpty { null }
            dao.insert(Chat(title = title, createdAt = now()))
        }

    override suspend fun delete(id: Long) {
        translatingErrors(errorMessage = "Failed to delete chat") { dao.delete(id) }
    }
}
