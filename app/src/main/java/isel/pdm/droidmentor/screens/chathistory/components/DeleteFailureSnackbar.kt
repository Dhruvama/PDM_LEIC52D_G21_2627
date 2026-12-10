package isel.pdm.droidmentor.screens.chathistory.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.screens.chathistory.DeleteChatFailure
import isel.pdm.droidmentor.screens.chathistory.displayTitle

/**
 * Shows "Could not delete "<title>"" for [failure] in [snackbarHostState] each time it changes,
 * and reports when it has been shown, so the next failure (if any) can be published.
 *
 * @param failure The delete failure to report; `null` if there is none.
 * @param snackbarHostState The host the snackbar is shown in.
 * @param onShown Called once the snackbar goes away.
 */
@Composable
fun DeleteFailureSnackbarEffect(
    failure: DeleteChatFailure?,
    snackbarHostState: SnackbarHostState,
    onShown: () -> Unit,
) {
    // Resolved here, not in the effect, since stringResource needs a composable context
    val message = failure?.let { stringResource(R.string.chat_history_delete_failed, it.chat.displayTitle()) }

    LaunchedEffect(failure) {
        if (message == null) return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        onShown()
    }
}