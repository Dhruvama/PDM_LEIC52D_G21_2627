package isel.pdm.droidmentor.screens.activechat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.res.stringResource
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import isel.pdm.droidmentor.screens.activechat.components.MessageListComponent
import isel.pdm.droidmentor.ui.components.ErrorBanner
import isel.pdm.droidmentor.ui.components.OfflineBanner
import isel.pdm.droidmentor.ui.components.animations.particlelogo.ParticleLogoColors
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.PresetThemes
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

/**
 * The body of the Active Chat screen for [state]: the offline and error banners, then the
 * messages (or the welcome of a new chat), or nothing while a saved chat is first read.
 *
 * Takes all the space it is given, so the composer below it stays in place.
 *
 * @param state What the screen shows.
 * @param onEditMessage Called with the user message whose "Edit" the user tapped.
 * @param onCopyMessage Called with the mentor message whose "Copy" the user tapped.
 * @param onRegenerateMessage Called with the mentor message whose "Regenerate" the user tapped.
 * @param onSuggestionClick Called with the text of the welcome's suggestion the user tapped.
 * @param onRetry Called when the user taps "Retry" on the error banner.
 * @param onDismissError Called when the user dismisses the error banner.
 * @param modifier Modifier applied to the body.
 * @param assembleLogo `true` when coming from the Title screen, so the welcome's logo
 * gathers from its cloud.
 * @param logoColors Colors of the welcome's logo chosen by the user, or `null` to use the theme.
 */
@Composable
internal fun ActiveChatScreenView(
    state: ActiveChatScreenState,
    onEditMessage: (ChatMessage) -> Unit,
    onCopyMessage: (ChatMessage) -> Unit,
    onRegenerateMessage: (ChatMessage) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
    assembleLogo: Boolean = false,
    logoColors: ParticleLogoColors? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (state.isOffline) {
            OfflineBanner()
        }
        if (state.status is ChatStatus.Failed) {
            ErrorBanner(
                message = stringResource(state.status.messageRes()),
                onRetryClick = onRetry,
                onDismissClick = onDismissError,
            )
        }
        if (state.isLoadingMessages) {
            // Empty while a saved chat is read, so the new-chat welcome doesn't flash. Takes the
            // list's space, so the composer stays in place. No spinner: it would only flash too.
            Box(modifier = Modifier.weight(1f))
        } else {
            MessageListComponent(
                messages = state.messages,
                isWaitingForReply = state.status is ChatStatus.Waiting,
                onEditMessage = onEditMessage,
                onCopyMessage = onCopyMessage,
                onRegenerateMessage = onRegenerateMessage,
                onSuggestionClick = onSuggestionClick,
                assembleLogo = assembleLogo,
                logoColors = logoColors,
                editingMessageId = state.editingMessageId,
                streamingMessageId = state.streamingMessageId,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

//==================================== TESTS/PREVIEWS ====================================//

@Composable
private fun PreviewContent(
    state: ActiveChatScreenState,
    colors: AppColors = DefaultDarkColors,
    logoColors: ParticleLogoColors? = null,
) {
    DroidMentorTheme(colors = colors) {
        Box(Modifier.fillMaxSize().glowBackground(LocalAppColors.current)) {
            ActiveChatScreenView(
                state = state,
                onEditMessage = { },
                onCopyMessage = { },
                onRegenerateMessage = { },
                onSuggestionClick = { },
                onRetry = { },
                onDismissError = { },
                logoColors = logoColors,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewLoadedPreview() = PreviewContent(previewLoadedState)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewLoadedLightPreview() = PreviewContent(previewLoadedState, DefaultLightColors)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewNewChatPreview() = PreviewContent(ActiveChatScreenState(), PresetThemes[1])

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewNewChatCustomLogoPreview() = PreviewContent(
    state = ActiveChatScreenState(),
    logoColors = ParticleLogoColors(
        main = Color(0xFF22D3EE),
        second = Color(0xFFA3E635),
        highlight = Color.White,
    ),
)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewLoadingMessagesPreview() =
    PreviewContent(ActiveChatScreenState(isLoadingMessages = true))

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewWaitingPreview() =
    PreviewContent(previewLoadedState.copy(status = ChatStatus.Waiting))

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewOfflinePreview() =
    PreviewContent(previewLoadedState.copy(isOffline = true))

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewErrorPreview() = PreviewContent(
    previewLoadedState.copy(
        status = ChatStatus.Failed.Service(UnknownRateLimitException(), ChatStatus.RetryAction.RequestReply),
    ),
)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewOfflineAndErrorPreview() = PreviewContent(
    previewLoadedState.copy(
        isOffline = true,
        status = ChatStatus.Failed.Service(InvalidApiKeyException(), ChatStatus.RetryAction.RequestReply),
    ),
)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewStorageErrorPreview() = PreviewContent(
    previewLoadedState.copy(
        status = ChatStatus.Failed.Storage(
            RecoverablePersistenceException(),
            ChatStatus.RetryAction.ReloadMessages,
        ),
    ),
)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ActiveChatScreenViewEditingPreview() =
    PreviewContent(previewLoadedState.copy(editingMessageId = previewMessages[2].id))

private val previewMessages = listOf(
    ChatMessage(
        id = 1L,
        author = Author.USER,
        text = "Why does my LazyColumn recompose every item when I add one message?",
    ),
    ChatMessage(
        id = 2L,
        author = Author.MENTOR,
        text = "Without stable keys, Compose identifies items by position. " +
                "Adding an item shifts the positions, so every item looks new.",
    ),
    ChatMessage(
        id = 3L,
        author = Author.USER,
        text = "How do I give them stable keys?",
    ),
    ChatMessage(
        id = 4L,
        author = Author.MENTOR,
        text = """
            Pass a key built from something unique, like the message id:
            ```kotlin
            LazyColumn {
                items(messages, key = { it.id }) { message ->
                    MessageBubble(message)
                }
            }
            ```
            Now only the new item is composed.
        """.trimIndent(),
    ),
)

private val previewLoadedState = ActiveChatScreenState(
    chatTitle = "LazyColumn recomposition",
    messages = previewMessages,
)
