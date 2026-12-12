package isel.pdm.droidmentor.adapters.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * The DataStore holding the user's credentials, kept in its own file (`credentials`) so that it
 * can be excluded from backups on its own. Being a property delegate, there is a single instance
 * per process, as DataStore requires.
 */
val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "credentials",
    corruptionHandler = CredentialsRepository.corruptionHandler,
)

/** Key under which the Gemini API key is stored. */
private val API_KEY = stringPreferencesKey("gemini_api_key")

/**
 * Stores the user's Gemini API key ("Bring Your Own Key") in the given [dataStore].
 *
 * The key is kept apart from the other settings so that it never leaves the device: the
 * `credentials` file must stay excluded in `backup_rules.xml` and `data_extraction_rules.xml`.
 *
 * @param dataStore Where the key is stored, normally [credentialsDataStore].
 */
class CredentialsRepository(private val dataStore: DataStore<Preferences>) {

    companion object {
        /**
         * The corruption handler to be used by the data store passed to the repository. If the
         * file cannot be parsed, its contents are replaced by an empty set of preferences: the
         * saved key is lost and the user must set it again in the Settings.
         * Without it, every read and write on a corrupted file fails until the app data is cleared.
         */
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
    }

    /**
     * The saved API key, or `null` if there is none. Emits again whenever the key changes.
     *
     * Fails with [UnrecoverablePersistenceException] if the file cannot be read: whoever
     * collects it decides what to do instead.
     */
    val apiKey: Flow<String?> = dataStore.data
        .catch { if (it is IOException) throw UnrecoverablePersistenceException("API key not read", it) else throw it }
        .map { prefs -> prefs[API_KEY] }

    /**
     * Saves [key] as the API key, replacing any previous one. The key is saved as given, without
     * being validated (see `ApiKeyValidator`).
     *
     * @throws UnrecoverablePersistenceException If the key cannot be written.
     */
    suspend fun saveApiKey(key: String) {
        edit("API key not saved") { prefs -> prefs[API_KEY] = key }
    }

    /**
     * Removes the saved API key, after which [apiKey] emits `null`. Ignored if there is none.
     *
     * @throws UnrecoverablePersistenceException If the change cannot be written.
     */
    suspend fun clear() {
        edit("API key not removed") { prefs -> prefs.remove(API_KEY) }
    }

    /**
     * Applies [transform] to the stored preferences, translating a failure to write them.
     * @throws UnrecoverablePersistenceException With [errorMessage], if they cannot be written.
     */
    private suspend fun edit(errorMessage: String, transform: suspend (MutablePreferences) -> Unit) {
        try {
            dataStore.edit(transform)
        } catch (e: IOException) {
            throw UnrecoverablePersistenceException(errorMessage, e)
        }
    }
}