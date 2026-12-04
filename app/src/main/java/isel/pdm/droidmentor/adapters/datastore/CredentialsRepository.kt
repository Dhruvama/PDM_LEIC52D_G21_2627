package isel.pdm.droidmentor.adapters.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * The DataStore holding the user's credentials, kept in its own file (`credentials`) so that it
 * can be excluded from backups on its own. Being a property delegate, there is a single instance
 * per process, as DataStore requires.
 */
val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(name = "credentials")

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

    /**
     * The saved API key, or `null` if there is none. Emits again whenever the key changes.
     *
     * If the file cannot be read, it is treated as empty: the key is reported as missing
     * (`null`) instead of failing the flow.
     */
    val apiKey: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[API_KEY] }

    /**
     * Saves [key] as the API key, replacing any previous one. The key is saved as given, without
     * being validated (see `ApiKeyValidator`).
     *
     * @throws IOException If the key cannot be written.
     */
    suspend fun saveApiKey(key: String) {
        dataStore.edit { prefs -> prefs[API_KEY] = key }
    }

    /**
     * Removes the saved API key, after which [apiKey] emits `null`. Ignored if there is none.
     *
     * @throws IOException If the change cannot be written.
     */
    suspend fun clear() {
        dataStore.edit { prefs -> prefs.remove(API_KEY) }
    }
}