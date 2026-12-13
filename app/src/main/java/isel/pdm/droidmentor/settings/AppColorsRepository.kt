package isel.pdm.droidmentor.settings

import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.ui.theme.AppColors
import kotlinx.coroutines.flow.Flow

/**
 * Keeps the colors chosen by the user.
 *
 * It lives in the app module, not in core, because [AppColors] is made of Compose colors.
 */
interface AppColorsRepository {

    /**
     * The saved colors, or `null` when the user has not chosen any (use the system colors).
     * Fails with a [PersistenceException] if they cannot be read.
     */
    val colors: Flow<AppColors?>

    /**
     * Saves [colors]. `null` removes the saved colors, so the system colors are used again.
     * @throws PersistenceException If they cannot be saved.
     */
    suspend fun save(colors: AppColors?)
}
