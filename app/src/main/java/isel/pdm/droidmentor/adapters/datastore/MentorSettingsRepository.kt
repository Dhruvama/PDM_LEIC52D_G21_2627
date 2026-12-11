package isel.pdm.droidmentor.adapters.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The `settings` DataStore file, with the mentor's preferences. Declared once per process. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = MentorSettingsRepository.corruptionHandler,
)

/** Key of the [GeminiModel] used by the mentor, stored by its name. */
private val MENTOR_MODEL = stringPreferencesKey("mentor_model")
/** Key of the [MentorLevel] the mentor answers for, stored by its name. */
private val MENTOR_LEVEL = stringPreferencesKey("mentor_level")
/** Key of whether the mentor includes code examples in its answers. */
private val CODE_EXAMPLES = booleanPreferencesKey("mentor_code_examples")
/** Key of whether the mentor prefers short answers. */
private val SHORT_ANSWERS = booleanPreferencesKey("mentor_short_answers")

/**
 * Stores the mentor's preferences ([MentorSettings]) in the given [dataStore].
 *
 * Everything in [MentorSettings] is stored here except the API key, which is kept apart by
 * [CredentialsRepository] so that it can be excluded from backups. The enums are stored by
 * their `name`, so renaming one of their values makes the saved value unreadable.
 *
 * @param dataStore Where the preferences are stored. The app shares the `settings` DataStore
 * with the theme colors; the keys are prefixed with `mentor_` so they don't collide.
 */
class MentorSettingsRepository(private val dataStore: DataStore<Preferences>) {

    companion object {
        /**
         * The corruption handler to be used by the data store passed to the repository. If the
         * file cannot be parsed, its contents are replaced by an empty set of preferences: every
         * preference goes back to its default until the user changes it again.
         * Without it, every read and write on a corrupted file fails until the app data is cleared.
         */
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
    }

    /**
     * The saved preferences, emitting again whenever they change. A preference that was never
     * saved takes its default: [GeminiModel.FLASH], [MentorLevel.INTERMEDIATE], with code
     * examples and without short answers.
     *
     * [MentorSettings.apiKey] is always empty here: the key is read from [CredentialsRepository].
     * Fails with [UnrecoverablePersistenceException] if the file cannot be read: whoever
     * collects it decides what to do instead.
     */
    val settings: Flow<MentorSettings> = dataStore.data
        .catch { if (it is IOException) throw UnrecoverablePersistenceException("Mentor settings not read", it) else throw it }
        .map { prefs ->
            MentorSettings(
                apiKey = "", // Not stored here: the key is read from the CredentialsRepository
                model = prefs[MENTOR_MODEL]?.let { GeminiModel.entries.find { e -> e.name == it } } ?: GeminiModel.FLASH,
                level = prefs[MENTOR_LEVEL]?.let { MentorLevel.valueOf(it) } ?: MentorLevel.INTERMEDIATE,
                codeExamples = prefs[CODE_EXAMPLES] ?: true,
                shortAnswers = prefs[SHORT_ANSWERS] ?: false
            )
        }

    /**
     * Saves the given [settings], replacing the previous ones. Their [MentorSettings.apiKey] is
     * ignored: save it with [CredentialsRepository.saveApiKey].
     *
     * @throws UnrecoverablePersistenceException If the preferences cannot be written.
     */
    suspend fun saveSettings(settings: MentorSettings) {
        edit("Mentor settings not saved") { prefs ->
            prefs[MENTOR_MODEL] = settings.model.name
            prefs[MENTOR_LEVEL] = settings.level.name
            prefs[CODE_EXAMPLES] = settings.codeExamples
            prefs[SHORT_ANSWERS] = settings.shortAnswers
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