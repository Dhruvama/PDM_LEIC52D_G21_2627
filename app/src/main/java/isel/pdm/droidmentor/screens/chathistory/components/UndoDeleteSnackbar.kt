package isel.pdm.droidmentor.screens.chathistory.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.history.ChatSummary

/**
 * Shows "Chat deleted · Undo" in [snackbarHostState] each time [undoableChat] changes, and
 * reports whether the user undid it or let the snackbar go away.

 *
 * @param undoableChat The chat whose deletion can still be undone; `null` if there is none.
 * @param snackbarHostState The host the snackbar is shown in.
 * @param onUndo Called with the chat when the user taps "Undo".
 * @param onUndoExpired Called with the chat when the snackbar goes away without "Undo" being tapped.
 */
@Composable
fun UndoDeleteSnackbarEffect(
    undoableChat: ChatSummary?,
    snackbarHostState: SnackbarHostState,
    onUndo: (ChatSummary) -> Unit,
    onUndoExpired: (ChatSummary) -> Unit,
) {
    val message = stringResource(R.string.chat_history_chat_deleted)
    val undoLabel = stringResource(R.string.chat_history_undo)

    // Changing the key cancels the previous snackbar
    LaunchedEffect(undoableChat) {
        val chat = undoableChat ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = undoLabel,
            duration = SnackbarDuration.Short,
        )
        when (result) {
            SnackbarResult.ActionPerformed -> onUndo(chat)
            SnackbarResult.Dismissed -> onUndoExpired(chat)
        }
    }
}
