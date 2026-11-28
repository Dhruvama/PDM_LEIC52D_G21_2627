package isel.pdm.droidmentor.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

private val ACTIVE_CHAT_ID = longPreferencesKey("active_chat_id")

class SessionRepository(private val dataStore: DataStore<Preferences>) {

    val activeChatId: Flow<Long?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[ACTIVE_CHAT_ID] }

    suspend fun saveActiveChat(id: Long?) {
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_CHAT_ID)
            else prefs[ACTIVE_CHAT_ID] = id
        }
    }
}