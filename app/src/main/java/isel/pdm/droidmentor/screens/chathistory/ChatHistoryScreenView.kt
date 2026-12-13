package isel.pdm.droidmentor.screens.chathistory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.UnrecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.screens.chathistory.components.ChatHistoryItem
import isel.pdm.droidmentor.screens.chathistory.components.EmptyHistory
import isel.pdm.droidmentor.screens.chathistory.components.LoadError
import isel.pdm.droidmentor.screens.chathistory.components.NoResults
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

/** Test tag of the list of saved chats. */
const val CHAT_HISTORY_LIST_TAG = "chat_history_list"

/** Test tag of the loading indicator shown while the chats are loaded. */
const val CHAT_HISTORY_LOADING_TAG = "chat_history_loading"

/** Keeps the list readable on tablets and in landscape. */
internal val CONTENT_MAX_WIDTH = 640.dp

/**
 * The body of the Chat History screen for [state]: a loading indicator, the empty history,
 * the load error, "no results" for the search, or the list of chats.
 *
 * [contentPadding] is applied around every state except the list, which takes it inside so it
 * can scroll under the navigation bar (edge-to-edge).
 *
 * @param state What the screen shows.
 * @param onChatClick Called with the chat the user tapped, to open it.
 * @param onDeleteClick Called with the chat whose "Delete" the user tapped. It only asks for the
 * deletion: confirming it is up to the caller.
 * @param onNewChatClick Called when the user taps "New chat" in the empty history.
 * @param onRetry Called when the user taps "Retry" after the chats could not be loaded.
 * @param modifier Modifier applied to the body.
 * @param contentPadding Padding the body must leave free, usually the Scaffold's inner padding.
 */
@Composable
internal fun ChatHistoryScreenView(
    state: ChatHistoryScreenState,
    onChatClick: (ChatSummary) -> Unit,
    onDeleteClick: (ChatSummary) -> Unit,
    onNewChatClick: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
) {
    // Consuming stops EmptyHistory's navigationBarsPadding() from adding the inset twice
    val body = modifier
        .fillMaxSize()
        .padding(contentPadding)
        .consumeWindowInsets(contentPadding)
    when (state) {
        ChatHistoryScreenState.Loading -> Box(body, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(
                color = LocalAppColors.current.accent,
                modifier = Modifier.testTag(CHAT_HISTORY_LOADING_TAG),
            )
        }

        ChatHistoryScreenState.Empty -> EmptyHistory(onNewChatClick = onNewChatClick, modifier = body)

        is ChatHistoryScreenState.Error -> LoadError(
            tip = stringResource(state.error.loadErrorTipRes()),
            onRetryClick = onRetry,
            modifier = body,
        )

        is ChatHistoryScreenState.Loaded ->
            if (state.chats.isEmpty()) {
                NoResults(query = state.searchQuery.trim(), modifier = body)
            } else {
                // The list goes under the navigation bar (edge-to-edge), so the
                // padding goes inside it instead of around it
                ChatList(
                    chats = state.chats,
                    onChatClick = onChatClick,
                    onDeleteClick = onDeleteClick,
                    contentPadding = contentPadding,
                    modifier = modifier.fillMaxSize(),
                )
            }
    }
}

/** The saved chats, with room at the bottom so the last one isn't hidden by "New chat". */
@Composable
private fun ChatList(
    chats: List<ChatSummary>,
    onChatClick: (ChatSummary) -> Unit,
    onDeleteClick: (ChatSummary) -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val topPadding = contentPadding.calculateTopPadding()
    LazyColumn(
        modifier = modifier
            .fadeOutAbove(topPadding)
            .testTag(CHAT_HISTORY_LIST_TAG),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = topPadding + 8.dp,
            // The Scaffold doesn't leave room for the FAB
            bottom = contentPadding.calculateBottomPadding() + 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(chats, key = { it.id }) { chat ->
            ChatHistoryItem(
                chat = chat,
                onClick = { onChatClick(chat) },
                onDeleteClick = { onDeleteClick(chat) },
                modifier = Modifier
                    .widthIn(max = CONTENT_MAX_WIDTH)
                    .fillMaxWidth()
                    .animateItem(),
            )
        }
    }
}

/** How far above [fadeOutAbove]'s edge the content is already fully hidden. */
private val FADE_ABOVE_EDGE = 16.dp

/** How far below [fadeOutAbove]'s edge the content is fully opaque, matching the list's top gap. */
private val FADE_BELOW_EDGE = 8.dp

/**
 * Hides the content drawn above [edge] (measured from the top), fading it out as it gets there,
 * so the chats scrolling under the top bar and the search field don't show through them. What's
 * behind the content (the glow) stays visible. Content below the list's top gap is untouched.
 */
private fun Modifier.fadeOutAbove(edge: Dp): Modifier = this
    // Offscreen so DstIn masks only this content and not what's drawn behind it
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edgePx = edge.toPx()
        drawRect(
            // Outside startY..endY the gradient keeps its end colours: hidden above, opaque below
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black),
                startY = edgePx - FADE_ABOVE_EDGE.toPx(),
                endY = edgePx + FADE_BELOW_EDGE.toPx(),
            ),
            blendMode = BlendMode.DstIn,
        )
    }

//==================================== TESTS/PREVIEWS ====================================//

@Composable
private fun PreviewContent(state: ChatHistoryScreenState, colors: AppColors = DefaultDarkColors) {
    DroidMentorTheme(colors = colors) {
        Box(Modifier.glowBackground(LocalAppColors.current)) {
            ChatHistoryScreenView(
                state = state,
                onChatClick = { },
                onDeleteClick = { },
                onNewChatClick = { },
                onRetry = { },
            )
        }
    }
}

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewLoadingPreview() = PreviewContent(ChatHistoryScreenState.Loading)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewEmptyPreview() = PreviewContent(ChatHistoryScreenState.Empty)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewRecoverableErrorPreview() =
    PreviewContent(ChatHistoryScreenState.Error(RecoverablePersistenceException()))

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewUnrecoverableErrorPreview() =
    PreviewContent(ChatHistoryScreenState.Error(UnrecoverablePersistenceException()))

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewLoadedPreview() = PreviewContent(previewLoadedState)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewLoadedLightPreview() = PreviewContent(previewLoadedState, DefaultLightColors)

@Preview(widthDp = 400, heightDp = 700)
@Composable
private fun ChatHistoryScreenViewNoResultsPreview() =
    PreviewContent(ChatHistoryScreenState.Loaded(chats = emptyList(), searchQuery = "elden ring"))

private val previewNow = System.currentTimeMillis()

private val previewLoadedState = ChatHistoryScreenState.Loaded(
    chats = listOf(
        ChatSummary(
            id = 1L,
            title = "LazyColumn recomposition",
            lastMessage = "Now only the new item is composed.",
            lastUpdatedMillis = previewNow - 5 * 60_000L,
            messageCount = 4,
        ),
        ChatSummary(
            id = 2L,
            title = null,
            lastMessage = "Qual a diferença entre StateFlow e SharedFlow?",
            lastUpdatedMillis = previewNow - 3 * 60 * 60_000L,
            messageCount = 1,
        ),
        ChatSummary(
            id = 3L,
            title = "Coroutines e o ciclo de vida",
            lastMessage = "viewModelScope cancela tudo quando o ViewModel é limpo.",
            lastUpdatedMillis = previewNow - 2 * 24 * 60 * 60_000L,
            messageCount = 9,
        ),
    ),
)
