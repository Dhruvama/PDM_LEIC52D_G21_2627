package isel.pdm.droidmentor.ui.theme

import kotlinx.coroutines.flow.Flow

/**
 * Keeps the colors chosen by the user.
 *
 * It lives in the app module, not in core, because [AppColors] is made of Compose colors.
 */
interface AppColorsRepository {

    /** The saved colors, or `null` when the user has not chosen any (use the system colors). */
    val colors: Flow<AppColors?>

    /** Saves [colors]. `null` removes the saved colors, so the system colors are used again. */
    suspend fun save(colors: AppColors?)
}
