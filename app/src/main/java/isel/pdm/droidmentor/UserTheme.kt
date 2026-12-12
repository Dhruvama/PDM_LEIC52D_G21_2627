package isel.pdm.droidmentor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import isel.pdm.droidmentor.domain.PersistenceException
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import kotlinx.coroutines.flow.catch

/**
 * [isel.pdm.droidmentor.ui.theme.DroidMentorTheme] with the colors the user saved in Settings
 * (the system colors if there are none, or if they cannot be read). Updates live when they change.
 */
@Composable
fun UserTheme(content: @Composable () -> Unit) {
    val app = LocalContext.current.applicationContext as DroidMentorApplication
    val savedColors = remember(app) {
        app.appColorsRepository.colors
            .catch { if (it is PersistenceException) emit(null) else throw it }
    }
    val colors by savedColors.collectAsStateWithLifecycle(initialValue = null)
    DroidMentorTheme(colors = colors, content = content)
}