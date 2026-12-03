package isel.pdm.droidmentor.data.room

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.MessageRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.net.URI

/**
 * A [MessageRepository] that stores the messages in a Room database.
 *
 * Messages can only be added to chats that exist, i.e. created by [RoomConversationRepository] in
 * the same database. Adding to any other chat fails with a [PersistenceException].
 *
 * As required by the contract, errors are translated into [PersistenceException]s (see [translate]).
 *
 * @param dao The data access object of the messages.
 * @param now Gives the current time, in milliseconds since the epoch. Replaced in tests.
 */
class RoomMessageRepository(
    private val dao: MessageDao,
    private val now: () -> Long = System::currentTimeMillis,
) : MessageRepository {

    override fun messages(conversationId: Long): Flow<List<ChatMessage>> =
        dao.observeByConversation(conversationId)
            .map { messages -> messages.map { it.toChatMessage() } }
            .distinctUntilChanged() // Room also emits when the messages of other chats change
            .catch { error -> throw translate(error, errorMessage = "Failed to read messages") }

    override suspend fun add(
        conversationId: Long,
        author: Author,
        text: String,
        imageUri: URI?,
    ): Long = translatingErrors(errorMessage = "Failed to add message") {
        dao.insert(
            Message(
                conversationId = conversationId,
                author = author,
                text = text,
                imageUri = imageUri,
                sentAt = now(),
            )
        )
    }

    override suspend fun rewrite(conversationId: Long, messageId: Long, newText: String): Boolean =
        translatingErrors(errorMessage = "Failed to rewrite message") {
            dao.rewrite(conversationId, messageId, newText, sentAt = now())
        }

    override suspend fun deleteFrom(conversationId: Long, messageId: Long) {
        translatingErrors(errorMessage = "Failed to delete messages") {
            dao.deleteFrom(conversationId, messageId)
        }
    }
}
