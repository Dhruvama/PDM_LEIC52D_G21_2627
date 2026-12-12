package isel.pdm.droidmentor.adapters.fakes

import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.ChatRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlin.time.Duration.Companion.milliseconds

/** Maximum length of a chat title taken from its first message. */
private const val TITLE_MAX_LENGTH = 30

/**
 * A fake implementation of the [ChatRepository] interface, keeping the chats in memory.
 * We use it to have fine control over the repository behavior while developing the app.
 *
 * It is meant to be used only during development and in tests, confined to the main thread. It is
 * therefore not thread safe: each operation is atomic because it runs without suspending. The
 * collection is published through a state flow, so that all observable queries are updated after
 * each change.
 *
 * @param initialChats The chats that exist when the repository is created.
 */
class FakeChatRepository(
    initialChats: List<ChatSummary> = sampleChats,
) : ChatRepository {

    private val saved = MutableStateFlow(initialChats)

    private var nextId = (initialChats.maxOfOrNull { it.id } ?: 0L) + 1

    override val chats: Flow<List<ChatSummary>> = saved
        .map { chats -> chats.sortedByDescending { it.lastUpdatedMillis } }
        .onStart { delay(500.milliseconds) } // Simulate reading from the database

    /** Looks only in the title and the last message, as the fake does not keep the other messages. */
    // TODO change this
    override fun search(query: String): Flow<List<ChatSummary>> {
        val text = query.trim()
        return chats.map { list ->
            list.filter { chat ->
                text.isEmpty() ||
                    chat.title?.contains(text, ignoreCase = true) == true ||
                    chat.lastMessage.contains(text, ignoreCase = true)
            }
        }
    }

    /** Pretends the first message was already saved, so the chat has one message. */
    override suspend fun create(firstMessage: String): Long {
        delay(200.milliseconds) // Simulate writing to the database
        val chat = ChatSummary(
            id = nextId++,
            // A blank first message (only an image was sent) gives a chat without title, as in Room
            title = firstMessage.trim().take(TITLE_MAX_LENGTH).ifEmpty { null },
            lastMessage = firstMessage,
            lastUpdatedMillis = System.currentTimeMillis(),
            messageCount = 1,
        )
        saved.value = saved.value + chat
        return chat.id
    }

    override suspend fun delete(id: Long) {
        delay(200.milliseconds) // Simulate writing to the database
        saved.value = saved.value.filterNot { it.id == id }
    }
}

private const val HOUR_MILLIS = 60 * 60 * 1000L

/** Chats shown while there is no database yet, so the Chat History screen has content. */
private val sampleChats: List<ChatSummary>
    get() {
        val now = System.currentTimeMillis()
        return listOf(
            ChatSummary(1L, "O que é uma coroutine?", "Uma coroutine é uma computação suspensa…", now - 1 * HOUR_MILLIS, 4),
            ChatSummary(2L, "ViewModel vs Activity", "O ViewModel sobrevive a mudanças de configuração.", now - 5 * HOUR_MILLIS, 6),
            ChatSummary(3L, "Room com Flow", "Os DAOs podem devolver Flow para observar a tabela.", now - 26 * HOUR_MILLIS, 2),
            ChatSummary(4L, null, "Como uso o LazyColumn?", now - 72 * HOUR_MILLIS, 1),
        )
    }
