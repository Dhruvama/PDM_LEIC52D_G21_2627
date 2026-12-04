package isel.pdm.droidmentor.screens.settings

import isel.pdm.droidmentor.domain.settings.MentorSettings
import isel.pdm.droidmentor.ui.theme.AppColors

/**
 * Everything the Settings screen displays.
 *
 * @property colors The colors shown: the draft while they are being edited, otherwise the saved
 * ones. `null` means the system (dynamic) colors are used.
 * @property topLinked Whether the top accent and its glow are edited together, as one color.
 * @property bottomLinked Whether the bottom accent and its glow are edited together, as one color.
 * @property loaded Whether the saved settings have been read at least once.
 * @property mentor The mentor's settings, including the saved API key (empty if there is none).
 */
data class SettingsScreenState(
    val colors: AppColors? = null,
    val topLinked: Boolean = true,
    val bottomLinked: Boolean = true,
    val loaded: Boolean = false,
    val mentor: MentorSettings = MentorSettings(),
)