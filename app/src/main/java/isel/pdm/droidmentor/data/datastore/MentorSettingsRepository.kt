package isel.pdm.droidmentor.data.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import isel.pdm.droidmentor.domain.settings.GeminiModel
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.domain.settings.MentorSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val MENTOR_MODEL = stringPreferencesKey("mentor_model")
private val MENTOR_LEVEL = stringPreferencesKey("mentor_level")
private val CODE_EXAMPLES = booleanPreferencesKey("mentor_code_examples")
private val SHORT_ANSWERS = booleanPreferencesKey("mentor_short_answers")

class MentorSettingsRepository(private val dataStore: DataStore<Preferences>) {

    val settings: Flow<MentorSettings> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            MentorSettings(
                apiKey = "", // API key não vem daqui, vem do CredentialsRepository, pode-se ignorar esta prop na leitura
                model = prefs[MENTOR_MODEL]?.let { GeminiModel.valueOf(it) } ?: GeminiModel.FLASH,
                level = prefs[MENTOR_LEVEL]?.let { MentorLevel.valueOf(it) } ?: MentorLevel.INTERMEDIATE,
                codeExamples = prefs[CODE_EXAMPLES] ?: true,
                shortAnswers = prefs[SHORT_ANSWERS] ?: false
            )
        }

    suspend fun saveSettings(settings: MentorSettings) {
        dataStore.edit { prefs ->
            prefs[MENTOR_MODEL] = settings.model.name
            prefs[MENTOR_LEVEL] = settings.level.name
            prefs[CODE_EXAMPLES] = settings.codeExamples
            prefs[SHORT_ANSWERS] = settings.shortAnswers
        }
    }
}