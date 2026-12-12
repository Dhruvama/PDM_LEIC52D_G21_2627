package isel.pdm.droidmentor.adapters.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

// Support shared by the tests of the DataStore repositories.

/**
 * Creates a data store backed by a new file of [folder], named [fileName] (which must end in
 * `.preferences_pb`), using [corruptionHandler] if given.
 */
internal fun newTestDataStore(
    folder: TemporaryFolder,
    scope: CoroutineScope,
    fileName: String,
    corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? = null,
): DataStore<Preferences> =
    PreferenceDataStoreFactory.create(
        corruptionHandler = corruptionHandler,
        scope = scope,
        produceFile = { folder.newFile(fileName) },
    )

/**
 * Creates a data store over a new file of [folder] whose contents cannot be parsed as
 * preferences, using [corruptionHandler] if given.
 */
internal fun newCorruptedTestDataStore(
    folder: TemporaryFolder,
    scope: CoroutineScope,
    fileName: String,
    corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? = null,
): DataStore<Preferences> {
    val corrupted: File = folder.newFile(fileName).apply { writeText("not a preferences file") }
    return PreferenceDataStoreFactory.create(
        corruptionHandler = corruptionHandler,
        scope = scope,
        produceFile = { corrupted },
    )
}

/**
 * A data store whose reads and writes always fail with an I/O error, as when the underlying
 * storage is not accessible.
 */
internal class UnavailableDataStore : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw IOException("Simulated storage failure") }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        throw IOException("Simulated storage failure")
}
