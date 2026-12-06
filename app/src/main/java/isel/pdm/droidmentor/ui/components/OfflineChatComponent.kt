package isel.pdm.droidmentor.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

const val OFFLINE_CHAT_COMPONENT_TAG = "offline_chat_component"

/**
 * How the Active Chat behaves offline. This is the one place that decides it, so the screen
 * doesn't have to repeat the rules.
 *
 * - Sending is blocked: a question cannot reach the mentor without a connection, so it is not
 * sent and the composer is disabled.
 * - The history stays available: the messages are read from local storage (Room), not from
 * the network, so the chat can still be read and scrolled.
 *
 * Usage in the Active Chat screen:
 * ```
 * val offline = OfflineChatState(isOffline = state.isOffline)
 * OfflineChatComponent(state = offline)
 * ChatInputComponent(
 *     isInputEnabled = !offline.isSendBlocked,
 *     isSendEnabled = offline.allowsSend(state.canSend),
 *     ...
 * )
 * ```
 *
 * @property isOffline `true` when the device has no connection, as observed by the
 * `ConnectivityObserver`.
 */
@Immutable
data class OfflineChatState(val isOffline: Boolean) {

    /** `true` when the user cannot send messages (or edits) because there is no connection. */
    val isSendBlocked: Boolean
        get() = isOffline

    /**
     * Whether the chat's messages can be read. Always `true`, online or not: they are stored
     * on the device. Shows that being offline never hides the history.
     */
    val isHistoryAvailable: Boolean
        get() = true

    /**
     * Whether sending is allowed, joining the offline rule with the screen's own rules.
     *
     * @param otherwiseAllowed Whether the screen would allow sending if the device were online
     * (e.g. idle and with text in the composer).
     * @return `true` only if sending is not blocked and [otherwiseAllowed] is `true`.
     */
    fun allowsSend(otherwiseAllowed: Boolean): Boolean = !isSendBlocked && otherwiseAllowed
}

/**
 * Offline behavior of the Active Chat: shows the [OfflineBanner] while [state] is offline, and
 * hides it when the connection comes back. The banner slides in and out, so a short drop in the
 * network doesn't make the screen jump.
 *
 * It takes no space while online. Place it below the top bar and above the messages; whether
 * sending is blocked comes from [OfflineChatState.isSendBlocked].
 *
 * @param state The chat's offline state.
 * @param modifier Modifier applied to the component.
 */
@Composable
fun OfflineChatComponent(state: OfflineChatState, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = state.isOffline,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier.testTag(OFFLINE_CHAT_COMPONENT_TAG),
    ) {
        OfflineBanner()
    }
}

//==================================== TESTS/PREVIEWS ====================================//

@Preview(widthDp = 400)
@Composable
private fun OfflineChatComponentOfflineDarkPreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        OfflineChatPreviewContent(OfflineChatState(isOffline = true))
    }
}

@Preview(widthDp = 400)
@Composable
private fun OfflineChatComponentOfflineLightPreview() {
    DroidMentorTheme(colors = DefaultLightColors) {
        OfflineChatPreviewContent(OfflineChatState(isOffline = true))
    }
}

// Online: the component takes no space, only the text below is seen.
@Preview(widthDp = 400)
@Composable
private fun OfflineChatComponentOnlinePreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        OfflineChatPreviewContent(OfflineChatState(isOffline = false))
    }
}

/** The component, followed by what it says about sending and the history. */
@Composable
private fun OfflineChatPreviewContent(state: OfflineChatState) {
    val c = LocalAppColors.current
    Column(
        modifier = Modifier.glowBackground(c).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OfflineChatComponent(state = state)
        Text(
            text = "Send blocked: ${state.isSendBlocked} · History available: ${state.isHistoryAvailable}",
            style = MaterialTheme.typography.bodySmall,
            color = c.textSecondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}
