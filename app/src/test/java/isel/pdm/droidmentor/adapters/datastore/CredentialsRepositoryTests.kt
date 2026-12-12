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

class CredentialsRepositoryTests {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    /** A repository over a new, empty file, with the production corruption handler. */
    private fun newRepository(scope: CoroutineScope, fileName: String) = CredentialsRepository(
        newTestDataStore(tmpFolder, scope, fileName, CredentialsRepository.corruptionHandler)
    )

    // Reading and writing

    @Test
    fun `api key is null when none was saved`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "credentials_initial.preferences_pb")

        // Act
        val key = sut.apiKey.first()

        // Assert
        assertNull(key)
    }

    @Test
    fun `saved api key is read back unchanged`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "credentials_saved.preferences_pb")

        // Act
        sut.saveApiKey("AIza-test-key")

        // Assert
        assertEquals("AIza-test-key", sut.apiKey.first())
    }

    @Test
    fun `saving another api key replaces the previous one`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "credentials_replaced.preferences_pb")
        sut.saveApiKey("AIza-old-key")

        // Act
        sut.saveApiKey("AIza-new-key")

        // Assert
        assertEquals("AIza-new-key", sut.apiKey.first())
    }

    @Test
    fun `clear removes the saved api key`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "credentials_cleared.preferences_pb")
        sut.saveApiKey("AIza-test-key")

        // Act
        sut.clear()

        // Assert
        assertNull(sut.apiKey.first())
    }

    @Test
    fun `clear without a saved api key does nothing`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "credentials_clear_empty.preferences_pb")

        // Act
        sut.clear()

        // Assert
        assertNull(sut.apiKey.first())
    }

    // Storage failures are reported as persistence exceptions

    @Test
    fun `reading the api key when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = CredentialsRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.apiKey.first() }
        assertIs<IOException>(error.cause)
    }

    @Test
    fun `saving the api key when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = CredentialsRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.saveApiKey("AIza-test-key") }
        assertIs<IOException>(error.cause)
    }

    @Test
    fun `clearing the api key when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = CredentialsRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.clear() }
        assertIs<IOException>(error.cause)
    }

    // Corrupted storage

    @Test
    fun `reading a corrupted file without corruption handler throws a persistence exception`() = runTest {
        // Arrange
        val sut = CredentialsRepository(
            newCorruptedTestDataStore(tmpFolder, backgroundScope, "credentials_corrupted_no_handler.preferences_pb")
        )

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.apiKey.first() }
        assertIs<CorruptionException>(error.cause)
    }

    @Test
    fun `api key from a corrupted file with corruption handler is null`() = runTest {
        // Arrange
        val sut = CredentialsRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "credentials_corrupted_read.preferences_pb",
                CredentialsRepository.corruptionHandler,
            )
        )

        // Act
        val key = sut.apiKey.first()

        // Assert
        assertNull(key)
    }

    @Test
    fun `saving to a corrupted file with corruption handler persists the api key`() = runTest {
        // Arrange
        val sut = CredentialsRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "credentials_corrupted_write.preferences_pb",
                CredentialsRepository.corruptionHandler,
            )
        )

        // Act
        sut.saveApiKey("AIza-test-key")

        // Assert
        assertEquals("AIza-test-key", sut.apiKey.first())
    }
}
