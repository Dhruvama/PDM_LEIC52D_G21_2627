package isel.pdm.droidmentor.adapters.datastore

import androidx.datastore.core.CorruptionException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

class SessionRepositoryTests {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    /** A repository over a new, empty file, with the production corruption handler. */
    private fun newRepository(scope: CoroutineScope, fileName: String) = SessionRepository(
        newTestDataStore(tmpFolder, scope, fileName, SessionRepository.corruptionHandler)
    )

    // Reading and writing

    @Test
    fun `active chat is null when none was saved`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "session_initial.preferences_pb")

        // Act
        val id = sut.activeChatId.first()

        // Assert
        assertNull(id)
    }

    @Test
    fun `saved active chat is read back unchanged`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "session_saved.preferences_pb")

        // Act
        sut.saveActiveChat(42L)

        // Assert
        assertEquals(42L, sut.activeChatId.first())
    }

    @Test
    fun `saving another active chat replaces the previous one`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "session_replaced.preferences_pb")
        sut.saveActiveChat(1L)

        // Act
        sut.saveActiveChat(2L)

        // Assert
        assertEquals(2L, sut.activeChatId.first())
    }

    @Test
    fun `saving null forgets the active chat`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "session_forgotten.preferences_pb")
        sut.saveActiveChat(42L)

        // Act
        sut.saveActiveChat(null)

        // Assert
        assertNull(sut.activeChatId.first())
    }

    // Storage failures are reported as persistence exceptions

    @Test
    fun `reading the active chat when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = SessionRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.activeChatId.first() }
        assertIs<IOException>(error.cause)
    }

    @Test
    fun `saving the active chat when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = SessionRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.saveActiveChat(42L) }
        assertIs<IOException>(error.cause)
    }

    // Corrupted storage

    @Test
    fun `reading a corrupted file without corruption handler throws a persistence exception`() = runTest {
        // Arrange
        val sut = SessionRepository(
            newCorruptedTestDataStore(tmpFolder, backgroundScope, "session_corrupted_no_handler.preferences_pb")
        )

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.activeChatId.first() }
        assertIs<CorruptionException>(error.cause)
    }

    @Test
    fun `active chat from a corrupted file with corruption handler is null`() = runTest {
        // Arrange
        val sut = SessionRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "session_corrupted_read.preferences_pb",
                SessionRepository.corruptionHandler,
            )
        )

        // Act
        val id = sut.activeChatId.first()

        // Assert
        assertNull(id)
    }

    @Test
    fun `saving to a corrupted file with corruption handler persists the active chat`() = runTest {
        // Arrange
        val sut = SessionRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "session_corrupted_write.preferences_pb",
                SessionRepository.corruptionHandler,
            )
        )

        // Act
        sut.saveActiveChat(42L)

        // Assert
        assertEquals(42L, sut.activeChatId.first())
    }
}
