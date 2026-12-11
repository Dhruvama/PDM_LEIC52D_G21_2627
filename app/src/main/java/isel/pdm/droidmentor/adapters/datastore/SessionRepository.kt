package isel.pdm.droidmentor.adapters.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * The DataStore holding the state of the user's session, kept in its own file (`session`).
 * Being a property delegate, there is a single instance per process, as DataStore requires.
 */
val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "session",
    corruptionHandler = SessionRepository.corruptionHandler,
)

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

    companion object {
        /**
         * The corruption handler to be used by the data store passed to the repository. If the
         * file cannot be parsed, its contents are replaced by an empty set of preferences: no chat
         * is remembered, so the app starts on the title screen.
         * Without it, every read and write on a corrupted file fails until the app data is cleared.
         */
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
    }

    /**
     * The `id` of the chat that was open, or `null` if none was. Emits again whenever it changes.
     *
     * Fails with [UnrecoverablePersistenceException] if the file cannot be read: whoever
     * collects it decides what to do instead (e.g. start on the title screen).
     */
    val activeChatId: Flow<Long?> = dataStore.data
        .catch { if (it is IOException) throw UnrecoverablePersistenceException("Active chat not read", it) else throw it }
        .map { prefs -> prefs[ACTIVE_CHAT_ID] }

    /**
     * Saves the chat with the given [id] as the open one, replacing any previous one, or forgets
     * it when [id] is `null` (e.g. the chat was closed or deleted).
     *
     * @throws UnrecoverablePersistenceException If the change cannot be written.
     */
    suspend fun saveActiveChat(id: Long?) {
        edit("Active chat not saved ($id)") { prefs ->
            if (id == null) prefs.remove(ACTIVE_CHAT_ID)
            else prefs[ACTIVE_CHAT_ID] = id
        }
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