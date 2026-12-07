package isel.pdm.droidmentor.adapters.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URI

/**
 * Tests for [RoomMessageRepository] and [MessageDao]. The names have no spaces because they are
 * not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class RoomMessageRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var sut: RoomMessageRepository

    @Before
    fun setUp() {
        database = createTestDatabase()
        sut = RoomMessageRepository(database.messageDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun createChat(): Long =
        database.chatDao().insert(Chat(title = "chat", createdAt = 0))

    private suspend fun textsOf(chatId: Long) = sut.messages(chatId).first().map { it.text }

    // Adding and reading

    @Test
    fun chat_that_does_not_exist_has_no_messages() = runTest {
        // Act
        val messages = sut.messages(42).first()

        // Assert
        assertTrue(messages.isEmpty())
    }

    @Test
    fun add_persists_all_the_message_data() = runTest {
        // Arrange
        val chatId = createChat()
        val image = URI.create("content://images/1")

        // Act
        val id = sut.add(chatId, Author.USER, "look", image)

        // Assert
        assertEquals(
            listOf(ChatMessage(id, Author.USER, "look", image)),
            sut.messages(chatId).first(),
        )
    }

    @Test
    fun messages_are_oldest_first_even_if_the_clock_goes_back() = runTest {
        // Arrange
        val chatId = createChat()
        var time = 100L
        val repository = RoomMessageRepository(database.messageDao(), now = { time-- })

        // Act
        repository.add(chatId, Author.USER, "first")
        repository.add(chatId, Author.MENTOR, "second")

        // Assert
        assertEquals(listOf("first", "second"), textsOf(chatId))
    }

    @Test
    fun messages_flow_emits_after_each_change() = runTest {
        // Arrange
        val chatId = createChat()
        val emissions = Channel<List<ChatMessage>>(Channel.UNLIMITED)
        backgroundScope.launch { sut.messages(chatId).collect { emissions.send(it) } }
        assertTrue(emissions.receive().isEmpty())

        // Act & Assert
        sut.add(chatId, Author.USER, "q1")
        assertEquals(listOf("q1"), emissions.receive().map { it.text })

        sut.add(chatId, Author.MENTOR, "a1")
        assertEquals(listOf("q1", "a1"), emissions.receive().map { it.text })
    }

    // Updating

    @Test
    fun updateMessage_changes_only_the_text_of_that_message() = runTest {
        // Arrange
        val chatId = createChat()
        val image = URI.create("content://images/1")
        sut.add(chatId, Author.USER, "q1", image)
        val reply = sut.add(chatId, Author.MENTOR, "")

        // Act
        sut.updateMessage(reply, "A View")
        sut.updateMessage(reply, "A ViewModel holds state.")

        // Assert
        assertEquals(
            listOf(
                ChatMessage(reply - 1, Author.USER, "q1", image),
                ChatMessage(reply, Author.MENTOR, "A ViewModel holds state."),
            ),
            sut.messages(chatId).first(),
        )
    }

    @Test
    fun updateMessage_of_a_message_that_does_not_exist_changes_nothing() = runTest {
        // Arrange
        val chatId = createChat()
        sut.add(chatId, Author.USER, "q1")

        // Act
        sut.updateMessage(42, "changed")

        // Assert
        assertEquals(listOf("q1"), textsOf(chatId))
    }

    // Rewriting

    @Test
    fun rewrite_edits_the_message_and_deletes_only_the_ones_after_it_in_that_chat() = runTest {
        // Arrange
        val chatId = createChat()
        val otherChatId = createChat()
        val image = URI.create("content://images/1")
        sut.add(chatId, Author.USER, "q1")
        sut.add(chatId, Author.MENTOR, "a1")
        val edited = sut.add(chatId, Author.USER, "q2", image)
        sut.add(chatId, Author.MENTOR, "a2")
        sut.add(otherChatId, Author.USER, "other")
        sut.add(chatId, Author.USER, "q3")

        // Act
        val rewritten = sut.rewrite(chatId, edited, "q2 edited", image)

        // Assert
        assertTrue(rewritten)
        assertEquals(listOf("q1", "a1", "q2 edited"), textsOf(chatId))
        assertEquals(
            ChatMessage(edited, Author.USER, "q2 edited", image),
            sut.messages(chatId).first().last(),
        )
        assertEquals(listOf("other"), textsOf(otherChatId))
    }

    @Test
    fun rewrite_replaces_the_image_of_the_message() = runTest {
        // Arrange
        val chatId = createChat()
        val edited = sut.add(chatId, Author.USER, "q", URI.create("content://images/old"))
        val newImage = URI.create("content://images/new")

        // Act
        sut.rewrite(chatId, edited, "q", newImage)

        // Assert
        assertEquals(newImage, sut.messages(chatId).first().single().imageUri)
    }

    @Test
    fun rewrite_without_an_image_removes_the_one_the_message_had() = runTest {
        // Arrange
        val chatId = createChat()
        val edited = sut.add(chatId, Author.USER, "q", URI.create("content://images/old"))

        // Act
        sut.rewrite(chatId, edited, "q", null)

        // Assert
        assertNull(sut.messages(chatId).first().single().imageUri)
    }

    @Test
    fun rewrite_of_a_mentor_message_changes_nothing() = runTest {
        // Arrange
        val chatId = createChat()
        sut.add(chatId, Author.USER, "q1")
        val reply = sut.add(chatId, Author.MENTOR, "a1")
        sut.add(chatId, Author.USER, "q2")

        // Act
        val rewritten = sut.rewrite(chatId, reply, "changed", null)

        // Assert
        assertFalse(rewritten)
        assertEquals(listOf("q1", "a1", "q2"), textsOf(chatId))
    }

    @Test
    fun rewrite_of_a_message_from_another_chat_changes_nothing() = runTest {
        // Arrange
        val chatId = createChat()
        val otherChatId = createChat()
        val elsewhere = sut.add(otherChatId, Author.USER, "other")
        sut.add(chatId, Author.USER, "q1")

        // Act
        val rewritten = sut.rewrite(chatId, elsewhere, "changed", null)

        // Assert
        assertFalse(rewritten)
        assertEquals(listOf("q1"), textsOf(chatId))
        assertEquals(listOf("other"), textsOf(otherChatId))
    }

    @Test
    fun rewrite_that_fails_to_delete_keeps_the_original_text() = runTest {
        // Arrange
        val chatId = createChat()
        val edited = sut.add(chatId, Author.USER, "q1")
        sut.add(chatId, Author.MENTOR, "a1")
        database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER no_delete BEFORE DELETE ON messages " +
                "BEGIN SELECT RAISE(ABORT, 'delete failed'); END"
        )

        // Act & Assert
        assertUnrecoverable { sut.rewrite(chatId, edited, "changed", null) }
        assertEquals(listOf("q1", "a1"), textsOf(chatId))
    }

    // Deleting

    @Test
    fun delete_from_removes_the_message_and_all_after_it_only_in_that_chat() = runTest {
        // Arrange
        val chatId = createChat()
        val otherChatId = createChat()
        sut.add(chatId, Author.USER, "q1")
        val reply = sut.add(chatId, Author.MENTOR, "a1")
        sut.add(otherChatId, Author.USER, "other")
        sut.add(chatId, Author.USER, "q2")
        sut.add(chatId, Author.MENTOR, "a2")

        // Act
        sut.deleteFrom(chatId, reply)

        // Assert
        assertEquals(listOf("q1"), textsOf(chatId))
        assertEquals(listOf("other"), textsOf(otherChatId))
    }

    @Test
    fun delete_from_a_message_of_another_chat_changes_nothing() = runTest {
        // Arrange
        val chatId = createChat()
        val otherChatId = createChat()
        val elsewhere = sut.add(otherChatId, Author.USER, "other")
        sut.add(chatId, Author.USER, "q1")

        // Act
        sut.deleteFrom(chatId, elsewhere)

        // Assert
        assertEquals(listOf("q1"), textsOf(chatId))
        assertEquals(listOf("other"), textsOf(otherChatId))
    }

    // Error translation

    @Test
    fun add_to_a_chat_that_does_not_exist_is_reported_as_unrecoverable() = runTest {
        // Act & Assert
        assertUnrecoverable { sut.add(42, Author.USER, "q1") }
    }

    @Test
    fun corrupted_stored_data_is_reported_as_unrecoverable() = runTest {
        // Arrange
        val chatId = createChat()
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO messages (chat_id, author, text, sent_at) " +
                "VALUES ($chatId, 'NOBODY', 'q1', 0)"
        )

        // Act & Assert
        assertUnrecoverable { sut.messages(chatId).first() }
    }

    private suspend fun assertUnrecoverable(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: UnrecoverablePersistenceException) {
            return
        }
        fail("Expected UnrecoverablePersistenceException")
    }
}
