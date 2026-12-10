package isel.pdm.droidmentor.screens.chathistory.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

/**
 * Shows the snackbars of [hostState] in the app's colors instead of Material's defaults.
 * It hosts both the "Chat deleted · Undo" and the delete failure snackbars.
 *
 * @param hostState The host whose snackbars are shown.
 * @param modifier Modifier applied to the snackbar host.
 */
@Composable
fun ChatHistorySnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState, modifier) { data -> ChatHistorySnackbar(data) }
}

/** One snackbar in the app's colours, with the action in the accent color. */
@Composable
private fun ChatHistorySnackbar(data: SnackbarData) {
    val c = LocalAppColors.current
    val shape = RoundedCornerShape(16.dp)

    Snackbar(
        snackbarData = data,
        shape = shape,
        containerColor = c.surface,
        contentColor = c.textPrimary,
        actionColor = c.accent,
    )
}

//==================================== TESTS/PREVIEWS ====================================//

/** Fixed snackbar data, since a real one only exists while [SnackbarHostState] is showing it. */
private class PreviewSnackbarData(message: String, actionLabel: String?) : SnackbarData {
    override val visuals = object : SnackbarVisuals {
        override val message = message
        override val actionLabel = actionLabel
        override val withDismissAction = false
        override val duration = SnackbarDuration.Short
    }

    override fun performAction() {}
    override fun dismiss() {}
}

@Composable
private fun PreviewContent(colors: AppColors, message: String, actionLabel: String? = null) {
    DroidMentorTheme(colors = colors) {
        Box(Modifier.glowBackground(LocalAppColors.current).padding(16.dp)) {
            ChatHistorySnackbar(PreviewSnackbarData(message, actionLabel))
        }
    }
}

@Composable
private fun UndoDeletePreviewContent(colors: AppColors) = PreviewContent(
    colors = colors,
    message = stringResource(R.string.chat_history_chat_deleted),
    actionLabel = stringResource(R.string.chat_history_undo),
)

@Composable
private fun DeleteFailurePreviewContent(colors: AppColors) = PreviewContent(
    colors = colors,
    message = stringResource(R.string.chat_history_delete_failed, "Coroutines vs threads"),
)

@Preview(widthDp = 400)
@Composable
private fun UndoDeleteSnackbarDarkPreview() = UndoDeletePreviewContent(DefaultDarkColors)

@Preview(widthDp = 400)
@Composable
private fun UndoDeleteSnackbarLightPreview() = UndoDeletePreviewContent(DefaultLightColors)

@Preview(widthDp = 400)
@Composable
private fun DeleteFailureSnackbarDarkPreview() = DeleteFailurePreviewContent(DefaultDarkColors)

@Preview(widthDp = 400)
@Composable
private fun DeleteFailureSnackbarLightPreview() = DeleteFailurePreviewContent(DefaultLightColors)
