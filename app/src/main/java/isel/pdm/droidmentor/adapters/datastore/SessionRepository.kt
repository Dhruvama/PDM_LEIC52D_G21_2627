package isel.pdm.droidmentor.adapters.datastore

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

/**
 * The DataStore holding the state of the user's session, kept in its own file (`session`).
 * Being a property delegate, there is a single instance per process, as DataStore requires.
 */
val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "session")

/** Key of the `id` of the chat that was open when the app was left. */
private val ACTIVE_CHAT_ID = longPreferencesKey("active_chat_id")

/**
 * Remembers which chat was open, so the app can reopen it on the next launch instead of
 * starting on the title screen.
 *
 * Only the chat's `id` is stored: the chat itself lives in the chat repository, and may have
 * been deleted meanwhile, so whoever reads [activeChatId] must check that it still exists.
 *
 * @param dataStore Where the session is stored, normally [sessionDataStore].
 */
class SessionRepository(private val dataStore: DataStore<Preferences>) {

    /**
     * The `id` of the chat that was open, or `null` if none was. Emits again whenever it changes.
     *
     * If the file cannot be read, it is treated as empty: no chat is reported as open (`null`)
     * instead of failing the flow, so the app just starts on the title screen.
     */
    val activeChatId: Flow<Long?> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[ACTIVE_CHAT_ID] }

    /**
     * Saves the chat with the given [id] as the open one, replacing any previous one, or forgets
     * it when [id] is `null` (e.g. the chat was closed or deleted).
     *
     * @throws IOException If the change cannot be written.
     */
    suspend fun saveActiveChat(id: Long?) {
        dataStore.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_CHAT_ID)
            else prefs[ACTIVE_CHAT_ID] = id
        }
    }
}