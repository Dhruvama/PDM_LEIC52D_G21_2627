package isel.pdm.droidmentor.adapters.datastore

import androidx.datastore.core.CorruptionException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.domain.settings.MentorSettings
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

class MentorSettingsRepositoryTests {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    /** Settings with every field different from its default, so that a field not saved is noticed. */
    private val someSettings = MentorSettings(
        apiKey = "",
        model = GeminiModel.PRO,
        level = MentorLevel.SENIOR,
        codeExamples = false,
        shortAnswers = true,
    )

    /** A repository over a new, empty file, with the production corruption handler. */
    private fun newRepository(scope: CoroutineScope, fileName: String) = MentorSettingsRepository(
        newTestDataStore(tmpFolder, scope, fileName, MentorSettingsRepository.corruptionHandler)
    )

    // Reading and writing

    @Test
    fun `settings take their defaults when none were saved`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "settings_initial.preferences_pb")

        // Act
        val settings = sut.settings.first()

        // Assert
        assertEquals(MentorSettings(), settings)
    }

    @Test
    fun `saved settings are read back unchanged`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "settings_saved.preferences_pb")

        // Act
        sut.saveSettings(someSettings)

        // Assert
        assertEquals(someSettings, sut.settings.first())
    }

    @Test
    fun `saving other settings replaces the previous ones`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "settings_replaced.preferences_pb")
        val otherSettings = someSettings.copy(model = GeminiModel.FLASH, level = MentorLevel.BEGINNER)
        sut.saveSettings(someSettings)

        // Act
        sut.saveSettings(otherSettings)

        // Assert
        assertEquals(otherSettings, sut.settings.first())
    }

    @Test
    fun `the api key is not saved with the settings`() = runTest {
        // Arrange
        val sut = newRepository(backgroundScope, "settings_no_key.preferences_pb")

        // Act
        sut.saveSettings(someSettings.copy(apiKey = "AIza-test-key"))

        // Assert
        assertEquals("", sut.settings.first().apiKey)
    }

    // Storage failures are reported as persistence exceptions

    @Test
    fun `reading the settings when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = MentorSettingsRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.settings.first() }
        assertIs<IOException>(error.cause)
    }

    @Test
    fun `saving the settings when the storage fails throws a persistence exception`() = runTest {
        // Arrange
        val sut = MentorSettingsRepository(UnavailableDataStore())

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.saveSettings(someSettings) }
        assertIs<IOException>(error.cause)
    }

    // Corrupted storage

    @Test
    fun `reading a corrupted file without corruption handler throws a persistence exception`() = runTest {
        // Arrange
        val sut = MentorSettingsRepository(
            newCorruptedTestDataStore(tmpFolder, backgroundScope, "settings_corrupted_no_handler.preferences_pb")
        )

        // Act & Assert
        val error = assertFailsWith<UnrecoverablePersistenceException> { sut.settings.first() }
        assertIs<CorruptionException>(error.cause)
    }

    @Test
    fun `settings from a corrupted file with corruption handler take their defaults`() = runTest {
        // Arrange
        val sut = MentorSettingsRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "settings_corrupted_read.preferences_pb",
                MentorSettingsRepository.corruptionHandler,
            )
        )

        // Act
        val settings = sut.settings.first()

        // Assert
        assertEquals(MentorSettings(), settings)
    }

    @Test
    fun `saving to a corrupted file with corruption handler persists the settings`() = runTest {
        // Arrange
        val sut = MentorSettingsRepository(
            newCorruptedTestDataStore(
                tmpFolder, backgroundScope, "settings_corrupted_write.preferences_pb",
                MentorSettingsRepository.corruptionHandler,
            )
        )

        // Act
        sut.saveSettings(someSettings)

        // Assert
        assertEquals(someSettings, sut.settings.first())
    }
}
