package isel.pdm.droidmentor.adapters.datastore

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.AppColorsRepository
import isel.pdm.droidmentor.ui.theme.ColorPair
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * An [AppColorsRepository] that stores the colors in a data store, each as an ARGB Int.
 *
 * @param dataStore Where the colors are kept.
 */
class DataStoreAppColorsRepository(
    private val dataStore: DataStore<Preferences>
) : AppColorsRepository {

    companion object {
        private val TOP_GLOW = intPreferencesKey("colors_top_glow")
        private val TOP_ACCENT = intPreferencesKey("colors_top_accent")
        private val BOTTOM_GLOW = intPreferencesKey("colors_bottom_glow")
        private val BOTTOM_ACCENT = intPreferencesKey("colors_bottom_accent")
        private val BACKGROUND = intPreferencesKey("colors_background")

        /**
         * The corruption handler to be used by the data store passed to the repository. If the
         * file cannot be parsed, its contents are replaced by an empty set of preferences: the
         * saved colors are lost and the system colors are used until the user chooses others.
         * Without it, every read and write on a corrupted file fails until the app data is cleared.
         */
        val corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
    }

    /**
     * The saved colors, or `null` when the user has not chosen any (use the system colors).
     * Fails with [UnrecoverablePersistenceException] if the file cannot be read.
     */
    override val colors: Flow<AppColors?> = dataStore.data
        .catch { if (it is IOException) throw UnrecoverablePersistenceException("Colors not read", it) else throw it }
        .map { prefs ->
            val topGlow = prefs[TOP_GLOW]
            val topAccent = prefs[TOP_ACCENT]
            val bottomGlow = prefs[BOTTOM_GLOW]
            val bottomAccent = prefs[BOTTOM_ACCENT]
            val background = prefs[BACKGROUND]
            // If any key is missing the saved colors are incomplete: use the system ones.
            if (topGlow == null || topAccent == null || bottomGlow == null ||
                bottomAccent == null || background == null
            ) {
                null
            } else {
                AppColors(
                    top = ColorPair(Color(topGlow), Color(topAccent)),
                    bottom = ColorPair(Color(bottomGlow), Color(bottomAccent)),
                    background = Color(background),
                )
            }
        }

    /**
     * Saves [colors]. `null` removes the saved colors, so the system colors are used again.
     * @throws UnrecoverablePersistenceException If the colors cannot be written.
     */
    override suspend fun save(colors: AppColors?) {
        edit("Colors not saved") { prefs ->
            if (colors == null) {
                prefs.remove(TOP_GLOW)
                prefs.remove(TOP_ACCENT)
                prefs.remove(BOTTOM_GLOW)
                prefs.remove(BOTTOM_ACCENT)
                prefs.remove(BACKGROUND)
            } else {
                prefs[TOP_GLOW] = colors.top.glow.toArgb()
                prefs[TOP_ACCENT] = colors.top.rawAccent.toArgb()
                prefs[BOTTOM_GLOW] = colors.bottom.glow.toArgb()
                prefs[BOTTOM_ACCENT] = colors.bottom.rawAccent.toArgb()
                prefs[BACKGROUND] = colors.background.toArgb()
            }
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
