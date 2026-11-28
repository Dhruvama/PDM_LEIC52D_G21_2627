package isel.pdm.droidmentor.screens.chathistory.components

import android.annotation.SuppressLint
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

const val LOAD_ERROR_TAG = "load_error"
const val LOAD_ERROR_RETRY_TAG = "load_error_retry"

/**
 * Shown when the saved chats could not be loaded: a short message and a button to try again.
 *
 * @param onRetryClick Called when the user taps "Retry".
 */
@SuppressLint("SuspiciousIndentation")
@Composable
fun LoadError(onRetryClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalAppColors.current
        Column(
        modifier = modifier
            .padding(32.dp)
            .testTag(LOAD_ERROR_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.chat_history_load_error),
            color = c.textSecondary,
            textAlign = TextAlign.Center,
        )
        TextButton(
            onClick = onRetryClick,
            modifier = Modifier.testTag(LOAD_ERROR_RETRY_TAG),
        ) {
            Text(stringResource(R.string.error_banner_retry), color = c.accent)
        }
    }
}

@Preview(widthDp = 400, heightDp = 300)
@Composable
private fun LoadErrorDarkPreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        LoadError(
            onRetryClick = { },
            modifier = Modifier.fillMaxSize().glowBackground(LocalAppColors.current),
        )
    }
}

@Preview(widthDp = 400, heightDp = 300)
@Composable
private fun LoadErrorLightPreview() {
    DroidMentorTheme(colors = DefaultLightColors) {
        LoadError(
            onRetryClick = { },
            modifier = Modifier.fillMaxSize().glowBackground(LocalAppColors.current),
        )
    }
}