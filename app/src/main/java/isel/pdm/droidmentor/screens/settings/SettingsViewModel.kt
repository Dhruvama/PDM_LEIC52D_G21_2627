package isel.pdm.droidmentor.screens.settings

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.settings.ApiKeyRules
import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.AppColorsRepository
import isel.pdm.droidmentor.ui.theme.ColorPair
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * ViewModel of the Settings screen: the app's colors and the mentor's settings, API key included.
 *
 * The [state] is derived from two sources:
 * - What belongs only to this screen (the colors being edited and their link flags), changed by
 * the actions without touching the disk, so the screen updates live while editing.
 * - The saved colors, mentor settings and API key, observed in their repositories.
 *
 * Colors are only saved when the user confirms ([saveColors], [applyPreset], [useSystemColors]);
 * the mentor's settings are saved at once ([updateMentorSettings]). Saving runs in
 * `viewModelScope`, so it completes even if the screen goes away meanwhile.
 *
 * The API key is stored apart from the other mentor settings (see [CredentialsRepository]), and
 * joined to them here so the screen sees a single [MentorSettings].
 *
 * Whenever the user types a new key, it is checked with Gemini by [apiKeyValidator], once they
 * stop typing for [KEY_CHECK_DEBOUNCE]; the result is shown as [SettingsScreenState.apiKeyStatus].
 * The user can also check the key again ([checkApiKey]), e.g. after reconnecting. A key is
 * saved even if the check fails: it may only have failed because the device was offline.
 */
class SettingsViewModel(
    private val colorsRepository: AppColorsRepository,
    private val mentorSettingsRepository: MentorSettingsRepository,
    private val credentialsRepository: CredentialsRepository,
    private val apiKeyValidator: ApiKeyValidator,
) : ViewModel() {

    private val logTag = buildLogTag(this::class.java.simpleName)

    /**
     * The part of the state that belongs only to this screen and changes in real-time
     * without hitting the disk (e.g. while dragging color sliders).
     *
     * @property draftColors The colors being edited, not saved yet.
     * @property isEditingColors Whether the user is changing the colors: while `true`, the screen
     * shows [draftColors] and these link flags instead of the saved values.
     * @property topLinked Whether the top accent and glow are linked, while editing.
     * @property bottomLinked Whether the bottom accent and glow are linked, while editing.
     * @property keyCheck The last check of the API key, or `null` if none was made.
     */
    private data class LocalSettingsState(
        val draftColors: AppColors? = null,
        val isEditingColors: Boolean = false, // True if the user is actively changing colors
        val topLinked: Boolean = true,
        val bottomLinked: Boolean = true,
        val keyCheck: KeyCheck? = null,
    )

    /**
     * A check of the API key with Gemini.
     * @property key The key that was (or is being) checked.
     * @property status How the check went.
     */
    private data class KeyCheck(val key: String, val status: ApiKeyStatus)

    private val _local = MutableStateFlow(LocalSettingsState())

    /** The check of the API key in progress, if any. A newer check cancels it. */
    private var keyCheckJob: Job? = null

    /**
     * What the screen shows: the local state (draft colors, linking) combined with the saved
     * colors, mentor settings and API key.
     *
     * While not editing, the link flags are derived from the saved colors (linked when the
     * accent equals its glow). Observed only while collected, and for [STOP_TIMEOUT] afterward,
     * so that observation survives configuration changes.
     *
     * A saved value that cannot be read is shown as its default (system colors, default mentor
     * settings, no API key), so the screen still opens and the user can save it again.
     */
    val state: StateFlow<SettingsScreenState> =
        combine(
            _local,
            colorsRepository.colors.orOnPersistenceError(null, "colors"),
            mentorSettingsRepository.settings.orOnPersistenceError(MentorSettings(), "mentor settings"),
            credentialsRepository.apiKey.orOnPersistenceError(null, "API key"),
            ::toScreenState,
        ).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT.inWholeMilliseconds),
            initialValue = SettingsScreenState(),
        )

    /** Changes the colors being edited, without saving (so the screen updates live). */
    fun changeColors(colors: AppColors) {
        _local.update { it.copy(draftColors = colors, isEditingColors = true) }
    }

    /** Links or unlinks the top accent and its glow, entering edit mode. Nothing is saved. */
    fun changeTopLinked(linked: Boolean) {
        _local.update { it.copy(topLinked = linked, isEditingColors = true) }
    }

    /** Links or unlinks the bottom accent and its glow, entering edit mode. Nothing is saved. */
    fun changeBottomLinked(linked: Boolean) {
        _local.update { it.copy(bottomLinked = linked, isEditingColors = true) }
    }

    /**
     * Saves the colors currently being edited and leaves edit mode, so the screen shows the
     * saved colors again. Ignored if no colors were changed.
     */
    fun saveColors() {
        val colorsToSave = _local.value.draftColors ?: return
        saveColorsAndStopEditing(colorsToSave)
    }

    /** Saves the [preset] colors at once, discarding any colors being edited. */
    fun applyPreset(preset: AppColors) {
        saveColorsAndStopEditing(preset)
    }

    /**
     * Goes back to the system (dynamic) colors, by saving no custom colors, and discards any
     * colors being edited.
     */
    fun useSystemColors() {
        saveColorsAndStopEditing(null)
    }

    /**
     * Saves [newSettings] at once. The API key goes to [CredentialsRepository]; a blank key
     * removes the saved one.
     *
     * If the key changed, it is checked with Gemini once the user stops typing for
     * [KEY_CHECK_DEBOUNCE] (see [checkApiKey]); changing only other settings (e.g. the model)
     * keeps the last result.
     */
    fun updateMentorSettings(newSettings: MentorSettings) {
        viewModelScope.launch {
            try {
                mentorSettingsRepository.saveSettings(newSettings)
                saveOrClearApiKey(newSettings.apiKey)
            } catch (e: PersistenceException) {
                // The exception never carries the key, so it can be logged
                Log.w(logTag, "mentor settings not saved", e)
            }
        }
        val key = newSettings.apiKey
        if (key != (_local.value.keyCheck?.key ?: state.value.mentor.apiKey)) {
            startKeyCheck(key, wait = KEY_CHECK_DEBOUNCE)
        }
    }

    /**
     * Checks the API key on screen with Gemini right away, replacing any check in progress.
     * Used when the user asks for it, e.g. to try again after a failure.
     * Ignored when there is no key.
     */
    fun checkApiKey() {
        startKeyCheck(_local.value.keyCheck?.key ?: state.value.mentor.apiKey, wait = Duration.ZERO)
    }

    //-----------------------------------------------------------------------------------------------------------------------//
    //-------------------------------------------------- SUPPORT FUNCTIONS --------------------------------------------------//
    //-----------------------------------------------------------------------------------------------------------------------//


    //------------------------------------------ Colors ------------------------------------------//
    /**
     * Saves [colors] (`null` for the system colors) and then leaves edit mode, so the screen
     * reads the colors from the repository again. If they cannot be saved, edit mode is kept,
     * so the colors being edited are not lost and the user can try again.
     */
    private fun saveColorsAndStopEditing(colors: AppColors?) {
        viewModelScope.launch {
            try {
                colorsRepository.save(colors)
                stopEditingColors()
            } catch (e: PersistenceException) {
                Log.w(logTag, "colors not saved", e)
            }
        }
    }

    /** Leaves edit mode and discards the draft colors. */
    private fun stopEditingColors() {
        _local.update { it.copy(isEditingColors = false, draftColors = null) }
    }

    //------------------------------------------ Mentor ------------------------------------------//
    /** Saves [apiKey] as the API key, or removes the saved one if [apiKey] is blank. */
    private suspend fun saveOrClearApiKey(apiKey: String) {
        if (apiKey.isBlank()) credentialsRepository.clear()
        else credentialsRepository.saveApiKey(apiKey)
    }

    /**
     * Checks [key] with Gemini after waiting [wait], replacing any check in progress (so only the
     * result for the last key typed is shown). Shows [ApiKeyStatus.Checking] meanwhile, then
     * [ApiKeyStatus.Valid] or [ApiKeyStatus.Failed]. A blank key is not checked: the status
     * goes back to [ApiKeyStatus.NotChecked].
     *
     * Runs in `viewModelScope`, so it is canceled if the user leaves the Settings.
     */
    private fun startKeyCheck(key: String, wait: Duration) {
        keyCheckJob?.cancel()
        if (!ApiKeyRules.isNotEmpty(key)) {
            _local.update { it.copy(keyCheck = null) }
            return
        }
        _local.update { it.copy(keyCheck = KeyCheck(key, ApiKeyStatus.Checking)) }
        keyCheckJob = viewModelScope.launch {
            delay(wait)
            val status = try {
                apiKeyValidator.validate(key)
                ApiKeyStatus.Valid
            } catch (e: RemoteServiceException) {
                // The exception never carries the key, so it can be logged
                Log.w(logTag, "API key check failed", e)
                ApiKeyStatus.Failed(e)
            }
            _local.update { it.copy(keyCheck = KeyCheck(key, status)) }
        }
    }

    //------------------------------------------ State -------------------------------------------//
    /**
     * The screen state for this [local] state and these saved values. [savedKey] is joined to
     * [savedMentor], since the API key is stored apart. Being called means every source has
     * emitted, so the state is [SettingsScreenState.loaded].
     */
    private fun toScreenState(
        local: LocalSettingsState,
        savedColors: AppColors?,
        savedMentor: MentorSettings,
        savedKey: String?,
    ): SettingsScreenState {
        val colors = displayedColors(local, savedColors)
        return SettingsScreenState(
            colors = colors,
            topLinked = if (local.isEditingColors) local.topLinked else colors?.top.isLinked(),
            bottomLinked = if (local.isEditingColors) local.bottomLinked else colors?.bottom.isLinked(),
            loaded = true,
            mentor = savedMentor.copy(apiKey = savedKey.orEmpty()),
            apiKeyStatus = local.keyCheck?.status ?: ApiKeyStatus.NotChecked,
        )
    }

    /**
     * This flow, emitting [fallback] instead of failing when the saved value cannot be read.
     * Only [PersistenceException]s are caught: any other exception is a bug and is rethrown.
     * @param what What is being read, for the log.
     */
    private fun <T> Flow<T>.orOnPersistenceError(fallback: T, what: String): Flow<T> =
        catch {
            if (it !is PersistenceException) throw it
            Log.w(logTag, "$what not read", it)
            emit(fallback)
        }

    /** The colors to show: the draft while editing, otherwise the saved ones. */
    private fun displayedColors(local: LocalSettingsState, savedColors: AppColors?): AppColors? =
        if (local.isEditingColors) local.draftColors else savedColors

    companion object {
        /**
         * How long the saved settings keep being observed after the screen stops collecting the
         * state, so that observation survives configuration changes (e.g. rotation).
         */
        val STOP_TIMEOUT: Duration = 5.seconds

        /**
         * How long the user must stop typing the API key before it is checked, so that Gemini
         * is not asked once per character.
         */
        val KEY_CHECK_DEBOUNCE: Duration = 800.milliseconds

        /**
         * Factory for creating instances of [SettingsViewModel].
         * @param colorsRepository the app's custom colors.
         * @param mentorSettingsRepository the mentor's settings.
         * @param credentialsRepository where the API key is stored.
         * @param apiKeyValidator checks the API key with the remote service.
         */
        fun factory(
            colorsRepository: AppColorsRepository,
            mentorSettingsRepository: MentorSettingsRepository,
            credentialsRepository: CredentialsRepository,
            apiKeyValidator: ApiKeyValidator,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    SettingsViewModel(
                        colorsRepository = colorsRepository,
                        mentorSettingsRepository = mentorSettingsRepository,
                        credentialsRepository = credentialsRepository,
                        apiKeyValidator = apiKeyValidator,
                    )
                }
            }
    }
}

/**
 * Whether the accent and the glow of this pair are the same color, so they are edited together.
 * With no custom colors (`null`, the system colors) they are considered linked.
 */
private fun ColorPair?.isLinked(): Boolean = this == null || rawAccent == glow