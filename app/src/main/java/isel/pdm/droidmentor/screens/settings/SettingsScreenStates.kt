package isel.pdm.droidmentor.screens.settings

import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.RemoteServiceException
import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.ui.theme.AppColors

/**
 * The result of checking the API key with Gemini, shown below the key field.
 * Only one can happen at a time, like `ChatStatus` in the Active Chat.
 */
sealed interface ApiKeyStatus {
    /** The key was not checked yet (or there is no key). The user can ask to check it. */
    data object NotChecked : ApiKeyStatus

    /** The key is being checked with Gemini. */
    data object Checking : ApiKeyStatus

    /** Gemini accepted the key. */
    data object Valid : ApiKeyStatus

    /**
     * The key could not be confirmed, with [error]: rejected by Gemini
     * ([InvalidApiKeyException]), or Gemini could not be asked (offline, rate limit, ...).
     */
    data class Failed(val error: RemoteServiceException) : ApiKeyStatus
}

/**
 * Everything the Settings screen displays.
 *
 * @property colors The colors shown: the draft while they are being edited, otherwise the saved
 * ones. `null` means the system (dynamic) colors are used.
 * @property topLinked Whether the top accent and its glow are edited together, as one color.
 * @property bottomLinked Whether the bottom accent and its glow are edited together, as one color.
 * @property loaded Whether the saved settings have been read at least once.
 * @property mentor The mentor's settings, including the saved API key (empty if there is none).
 * @property apiKeyStatus The result of checking the API key with Gemini.
 */
data class SettingsScreenState(
    val colors: AppColors? = null,
    val topLinked: Boolean = true,
    val bottomLinked: Boolean = true,
    val loaded: Boolean = false,
    val mentor: MentorSettings = MentorSettings(),
    val apiKeyStatus: ApiKeyStatus = ApiKeyStatus.NotChecked,
)
