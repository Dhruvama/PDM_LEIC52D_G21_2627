package isel.pdm.droidmentor.adapters.datastore

import androidx.compose.ui.graphics.Color
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.ColorPair
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.test.assertFailsWith

class DataStoreAppColorsRepositoryTests {

    @get:Rule
    val tmpFolder = TemporaryFolder()

    /** Colors with a different value in each field, so that a swapped field is noticed. */
    private val someColors = AppColors(
        top = ColorPair(glow = Color(0xFF112233), rawAccent = Color(0xFF445566)),
        bottom = ColorPair(glow = Color(0xFF778899), rawAccent = Color(0xFFAABBCC)),
        background = Color(0xFF0D0E0F),
    )

    /** Creates a data store backed by a new file in the temporary folder. */
    private fun newDataStore(scope: CoroutineScope, fileName: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = DataStoreAppColorsRepository.corruptionHandler,
            scope = scope,
            produceFile = { tmpFolder.newFile(fileName) }
        )

    /** Creates a file whose contents cannot be parsed as preferences. */
    private fun newCorruptedFile(name: String): File =
        tmpFolder.newFile(name).apply { writeText("not a preferences file") }

    // Reading and writing

    @Test
    fun `colors are null when none were saved`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(
            newDataStore(backgroundScope, "initial.preferences_pb")
        )

        // Act
        val colors = sut.colors.first()

        // Assert
        assertNull(colors)
    }

    @Test
    fun `saved colors are read back unchanged`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(
            newDataStore(backgroundScope, "saved.preferences_pb")
        )

        // Act
        sut.save(someColors)

        // Assert
        assertEquals(someColors, sut.colors.first())
    }

    @Test
    fun `saving other colors replaces the previous ones`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(
            newDataStore(backgroundScope, "replaced.preferences_pb")
        )
        val otherColors = someColors.copy(background = Color(0xFFF0F0F0))
        sut.save(someColors)

        // Act
        sut.save(otherColors)

        // Assert
        assertEquals(otherColors, sut.colors.first())
    }

    @Test
    fun `saving null removes the saved colors`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(
            newDataStore(backgroundScope, "removed.preferences_pb")
        )
        sut.save(someColors)

        // Act
        sut.save(null)

        // Assert
        assertNull(sut.colors.first())
    }

    // Storage failures

    @Test
    fun `colors fail with a persistence exception when the storage cannot be read`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(FailingDataStore())

        // Act & Assert
        assertFailsWith<UnrecoverablePersistenceException> { sut.colors.first() }
    }

    @Test
    fun `save fails with a persistence exception when the storage cannot be written`() = runTest {
        // Arrange
        val sut = DataStoreAppColorsRepository(FailingDataStore())

        // Act & Assert
        assertFailsWith<UnrecoverablePersistenceException> { sut.save(someColors) }
    }

    // Corrupted storage

    @Test
    fun `save to a corrupted file without corruption handler fails`() = runTest {
        // Arrange
        val corruptedFile = newCorruptedFile("corrupted_no_handler.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { corruptedFile }
        )
        val sut = DataStoreAppColorsRepository(dataStore)

        // Act & Assert
        assertFailsWith<UnrecoverablePersistenceException> { sut.save(someColors) }
    }

    @Test
    fun `colors from a corrupted file with corruption handler are null`() = runTest {
        // Arrange
        val corruptedFile = newCorruptedFile("corrupted_read.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            corruptionHandler = DataStoreAppColorsRepository.corruptionHandler,
            scope = backgroundScope,
            produceFile = { corruptedFile }
        )
        val sut = DataStoreAppColorsRepository(dataStore)

        // Act
        val colors = sut.colors.first()

        // Assert
        assertNull(colors)
    }

    @Test
    fun `save to a corrupted file with corruption handler persists the colors`() = runTest {
        // Arrange
        val corruptedFile = newCorruptedFile("corrupted_write.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            corruptionHandler = DataStoreAppColorsRepository.corruptionHandler,
            scope = backgroundScope,
            produceFile = { corruptedFile }
        )
        val sut = DataStoreAppColorsRepository(dataStore)

        // Act
        sut.save(someColors)

        // Assert
        assertEquals(someColors, sut.colors.first())
    }
}

/**
 * A data store whose reads and writes always fail with an I/O error, as when the underlying
 * storage is not accessible.
 */
private class FailingDataStore : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw IOException("Simulated storage failure") }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        throw IOException("Simulated storage failure")
}
