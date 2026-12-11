package isel.pdm.droidmentor.domain.settings

/**
 * Gemini models the user can pick.
 *
 * The ids are Gemini's "latest" aliases, which always point to the newest release of each model
 * (Google warns by email before changing it). A fixed version (e.g. `gemini-2.5-flash`) stops
 * working when Google shuts it down, and every request then fails with 404.
 *
 * @property id Id sent to the Gemini API. The display name lives in the app module.
 */
enum class GeminiModel(val id: String) {
    FLASH("gemini-flash-latest"),
    PRO("gemini-pro-latest"),
}