package isel.pdm.droidmentor.adapters.room

import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.history.ChatSummary
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests for [RoomChatRepository] and [ChatDao]. The names have no spaces because
 * they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class RoomChatRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var messages: RoomMessageRepository
    private lateinit var sut: RoomChatRepository

    /** The current time for the repositories, controlled by each test. */
    private var time = 0L

    @Before
    fun setUp() {
        database = createTestDatabase()
        messages = RoomMessageRepository(database.messageDao(), now = { time })
        sut = RoomChatRepository(database.chatDao(), now = { time })
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun search(text: String): List<Long> =
        database.chatDao().search(text).first().map { it.id }

    // Creating and listing

    @Test
    fun created_chat_without_messages_is_listed() = runTest {
        // Arrange
        time = 10

        // Act
        val id = sut.create("What is Room?")

        // Assert
        assertEquals(listOf(ChatSummary(id, "What is Room?", "", 10, 0)), sut.chats.first())
    }

    @Test
    fun long_first_message_is_shortened_in_the_title() = runTest {
        // Arrange
        val firstMessage = "word ".repeat(50)

        // Act
        sut.create(firstMessage)

        // Assert
        val title = checkNotNull(sut.chats.first().single().title)
        assertTrue(title.isNotEmpty() && title.length < firstMessage.length)
        assertTrue(firstMessage.startsWith(title))
    }

    @Test
    fun chat_created_from_a_blank_message_has_no_title() = runTest {
        // Act
        sut.create("  ")

        // Assert
        assertNull(sut.chats.first().single().title)
    }

    @Test
    fun summary_has_the_last_message_its_time_and_the_message_count() = runTest {
        // Arrange
        val id = sut.create("q1")
        time = 10
        messages.add(id, Author.USER, "q1")
        time = 20
        messages.add(id, Author.MENTOR, "a1")

        // Act
        val chats = sut.chats.first()

        // Assert
        assertEquals(listOf(ChatSummary(id, "q1", "a1", 20, 2)), chats)
    }

    @Test
    fun chats_are_sorted_by_last_message_most_recent_first() = runTest {
        // Arrange
        time = 10
        val older = sut.create("older")
        time = 20
        val newer = sut.create("newer")
        assertEquals(listOf(newer, older), sut.chats.first().map { it.id })

        // Act & Assert
        time = 30
        val message = messages.add(older, Author.USER, "q")
        assertEquals(listOf(older, newer), sut.chats.first().map { it.id })

        time = 40
        messages.add(newer, Author.USER, "q")
        assertEquals(listOf(newer, older), sut.chats.first().map { it.id })

        time = 50
        messages.rewrite(older, message, "q edited", null)
        assertEquals(listOf(older, newer), sut.chats.first().map { it.id })
    }

    @Test
    fun chats_flow_emits_when_a_message_is_added() = runTest {
        // Arrange
        val id = sut.create("q1")
        val emissions = Channel<List<ChatSummary>>(Channel.UNLIMITED)
        backgroundScope.launch { sut.chats.collect { emissions.send(it) } }
        assertEquals(0, emissions.receive().single().messageCount)

        // Act
        messages.add(id, Author.USER, "q1")

        // Assert
        assertEquals(1, emissions.receive().single().messageCount)
    }

    // Deleting

    @Test
    fun delete_removes_the_chat_and_only_its_messages() = runTest {
        // Arrange
        val deleted = sut.create("deleted")
        val kept = sut.create("kept")
        messages.add(deleted, Author.USER, "q1")
        messages.add(kept, Author.USER, "q2")

        // Act
        sut.delete(deleted)

        // Assert
        assertEquals(listOf(kept), sut.chats.first().map { it.id })
        assertTrue(messages.messages(deleted).first().isEmpty())
        assertEquals(1, messages.messages(kept).first().size)
    }

    @Test
    fun delete_of_a_chat_that_does_not_exist_changes_nothing() = runTest {
        // Arrange
        val id = sut.create("kept")

        // Act
        sut.delete(id + 1)

        // Assert
        assertEquals(listOf(id), sut.chats.first().map { it.id })
    }

    @Test
    fun id_of_the_most_recent_deleted_chat_is_not_reused() = runTest {
        // Arrange - Without AUTOINCREMENT, SQLite would give the deleted rowid to the next row
        sut.create("first")
        val deleted = sut.create("second")
        sut.delete(deleted)

        // Act
        val created = sut.create("third")

        // Assert
        assertNotEquals(deleted, created)
    }

    // Searching

    @Test
    fun search_finds_the_title_or_any_message_ignoring_case() = runTest {
        // Arrange
        val byTitle = sut.create("Room basics")
        val byOldMessage = sut.create("Storage")
        messages.add(byOldMessage, Author.USER, "should I use room?")
        messages.add(byOldMessage, Author.MENTOR, "yes")
        val unrelated = sut.create("Compose")
        messages.add(unrelated, Author.USER, "what is a modifier?")

        // Act
        val found = search(" ROOM ")

        // Assert
        assertEquals(setOf(byTitle, byOldMessage), found.toSet())
    }

    @Test
    fun search_takes_wildcards_literally() = runTest {
        // Arrange
        val percent = sut.create("100% Kotlin")
        val underscore = sut.create("snake_case")
        val backslash = sut.create("a\\b")
        sut.create("plain")

        // Act
        val foundByPercent = search("%")
        val foundByUnderscore = search("_")
        val foundByBackslash = search("\\")

        // Assert
        assertEquals(listOf(percent), foundByPercent)
        assertEquals(listOf(underscore), foundByUnderscore)
        assertEquals(listOf(backslash), foundByBackslash)
    }

    @Test
    fun blank_search_finds_every_chat_even_without_title() = runTest {
        // Arrange
        val ids = setOf(sut.create("titled"), sut.create(""))

        // Act
        val found = search("  ")

        // Assert
        assertEquals(ids, found.toSet())
    }

    // Error translation

    @Test
    fun database_errors_are_reported_as_unrecoverable() = runTest {
        // Arrange
        database.openHelper.writableDatabase.execSQL("DROP TABLE chats")

        // Act & Assert
        try {
            sut.create("q1")
        } catch (_: UnrecoverablePersistenceException) {
            return@runTest
        }
        fail("Expected UnrecoverablePersistenceException")
    }
}
