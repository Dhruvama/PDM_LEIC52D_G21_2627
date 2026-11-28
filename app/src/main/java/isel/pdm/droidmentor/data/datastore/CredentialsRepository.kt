package isel.pdm.droidmentor.data.datastore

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

val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(name = "credentials")

private val API_KEY = stringPreferencesKey("gemini_api_key")

class CredentialsRepository(private val dataStore: DataStore<Preferences>) {
    val apiKey: Flow<String?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[API_KEY] }

    suspend fun saveApiKey(key: String) {
        dataStore.edit { prefs -> prefs[API_KEY] = key }
    }

    suspend fun clear() {
        dataStore.edit { prefs -> prefs.remove(API_KEY) }
    }
}