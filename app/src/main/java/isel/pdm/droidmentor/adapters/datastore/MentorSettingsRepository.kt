package isel.pdm.droidmentor.adapters.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** The `settings` DataStore file. Declared once per process. Also holds the user's colors for now. */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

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

    /**
     * The saved preferences, emitting again whenever they change. A preference that was never
     * saved takes its default: [GeminiModel.FLASH], [MentorLevel.INTERMEDIATE], with code
     * examples and without short answers.
     *
     * [MentorSettings.apiKey] is always empty here: the key is read from [CredentialsRepository].
     * If the file cannot be read, every preference takes its default instead of failing the flow.
     */
    val settings: Flow<MentorSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            MentorSettings(
                apiKey = "", // API key não vem daqui, vem do CredentialsRepository, pode-se ignorar esta prop na leitura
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
     * @throws IOException If the preferences cannot be written.
     */
    suspend fun saveSettings(settings: MentorSettings) {
        dataStore.edit { prefs ->
            prefs[MENTOR_MODEL] = settings.model.name
            prefs[MENTOR_LEVEL] = settings.level.name
            prefs[CODE_EXAMPLES] = settings.codeExamples
            prefs[SHORT_ANSWERS] = settings.shortAnswers
        }
    }
}