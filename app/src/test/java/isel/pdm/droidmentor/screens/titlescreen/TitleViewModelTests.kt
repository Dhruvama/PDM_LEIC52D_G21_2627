package isel.pdm.droidmentor.screens.titlescreen

import isel.pdm.droidmentor.MainDispatcherRule
import isel.pdm.droidmentor.adapters.datastore.SessionRepository
import isel.pdm.droidmentor.adapters.datastore.UnavailableDataStore
import isel.pdm.droidmentor.adapters.datastore.newTestDataStore
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatRepository
import isel.pdm.droidmentor.domain.history.ChatSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The startup logic: where the app goes when it starts (see [TitleViewModel]). */
class TitleViewModelTests {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @get:Rule
    val tmpFolder = TemporaryFolder()

    /** A saved chat with the given [id]. */
    private fun chat(id: Long) = ChatSummary(id, "Chat $id", "Last message", 0L, 1)

    /** A session repository over a new, empty file, kept for as long as the test runs. */
    private fun TestScope.newSession(fileName: String) =
        SessionRepository(newTestDataStore(tmpFolder, backgroundScope, fileName))

    /** A chat repository whose chats cannot be read. */
    private class UnreadableChats : ChatRepository {
        override val chats: Flow<List<ChatSummary>> =
            flow { throw UnrecoverablePersistenceException("Simulated storage failure") }

        override fun search(query: String): Flow<List<ChatSummary>> = chats

        override suspend fun create(firstMessage: String): Long = error("Not used")
        override suspend fun delete(id: Long) = error("Not used")
    }

    @Test
    fun `launch without a remembered chat stays on the title`() = runTest {
        // Arrange
        val session = newSession("title_no_chat.preferences_pb")

        // Act
        val sut = TitleViewModel(session, FakeChatRepository(listOf(chat(1L))), restoreSession = true)

        // Assert
        assertEquals(StartupDestination.StayOnTitle, sut.destination.first())
    }

    @Test
    fun `launch with a remembered chat that exists reopens it`() = runTest {
        // Arrange
        val session = newSession("title_chat_exists.preferences_pb")
        session.saveActiveChat(2L)

        // Act
        val sut = TitleViewModel(session, FakeChatRepository(listOf(chat(1L), chat(2L))), restoreSession = true)

        // Assert
        assertEquals(StartupDestination.ActiveChat(2L), sut.destination.first())
    }

    @Test
    fun `launch with a remembered chat that was deleted stays on the title and forgets it`() = runTest {
        // Arrange
        val session = newSession("title_chat_deleted.preferences_pb")
        session.saveActiveChat(99L)

        // Act
        val sut = TitleViewModel(session, FakeChatRepository(listOf(chat(1L))), restoreSession = true)

        // Assert
        assertEquals(StartupDestination.StayOnTitle, sut.destination.first())
        assertNull(session.activeChatId.first())
    }

    @Test
    fun `coming back from inside the app stays on the title and keeps the remembered chat`() = runTest {
        // Arrange
        val session = newSession("title_from_inside.preferences_pb")
        session.saveActiveChat(1L)

        // Act
        val sut = TitleViewModel(session, FakeChatRepository(listOf(chat(1L))), restoreSession = false)

        // Assert
        assertEquals(StartupDestination.StayOnTitle, sut.destination.first())
        assertEquals(1L, session.activeChatId.first())
    }

    @Test
    fun `failing to read the session stays on the title`() = runTest {
        // Arrange
        val session = SessionRepository(UnavailableDataStore())

        // Act
        val sut = TitleViewModel(session, FakeChatRepository(listOf(chat(1L))), restoreSession = true)

        // Assert
        assertEquals(StartupDestination.StayOnTitle, sut.destination.first())
    }

    @Test
    fun `failing to read the chats stays on the title`() = runTest {
        // Arrange
        val session = newSession("title_chats_unreadable.preferences_pb")
        session.saveActiveChat(1L)

        // Act
        val sut = TitleViewModel(session, UnreadableChats(), restoreSession = true)

        // Assert
        assertEquals(StartupDestination.StayOnTitle, sut.destination.first())
    }
}
