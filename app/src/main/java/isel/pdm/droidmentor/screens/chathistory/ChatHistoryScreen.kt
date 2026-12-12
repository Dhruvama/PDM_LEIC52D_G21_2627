package isel.pdm.droidmentor.screens.chathistory

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import isel.pdm.droidmentor.screens.chathistory.components.ChatHistorySnackbarHost
import isel.pdm.droidmentor.screens.chathistory.components.ChatHistoryTopBar
import isel.pdm.droidmentor.screens.chathistory.components.ChatSearchField
import isel.pdm.droidmentor.screens.chathistory.components.DeleteChatConfirmation
import isel.pdm.droidmentor.screens.chathistory.components.DeleteFailureSnackbarEffect
import isel.pdm.droidmentor.screens.chathistory.components.NewChatButton
import isel.pdm.droidmentor.screens.chathistory.components.UndoDeleteSnackbarEffect
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.domain.history.matches
import isel.pdm.droidmentor.ui.theme.AppColors
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DefaultLightColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import isel.pdm.droidmentor.ui.theme.LocalAppColors
import isel.pdm.droidmentor.ui.theme.PresetThemes
import isel.pdm.droidmentor.ui.theme.modifiers.glowBackground

/** Test tag of the whole Chat History screen. */
const val CHAT_HISTORY_SCREEN_TAG = "chat_history_screen"

/**
 * Root of the Chat History screen: connects [viewModel] to the stateless screen content.
 *
 * @param viewModel Holds the saved chats and handles the user's actions.
 * @param onBack Called when the user taps the back button.
 * @param onOpenChat Called with the chat the user tapped, to open it.
 * @param onNewChat Called when the user taps "New chat".
 */
@Composable
fun ChatHistoryScreen(
    viewModel: ChatHistoryScreenViewModel,
    onBack: () -> Unit,
    onOpenChat: (ChatSummary) -> Unit,
    onNewChat: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val undoableChat by viewModel.undoableChat.collectAsStateWithLifecycle()
    val deleteFailure by viewModel.deleteFailure.collectAsStateWithLifecycle()
    ChatHistoryScreenContent(
        state = state,
        undoableChat = undoableChat,
        deleteFailure = deleteFailure,
        onBackClick = onBack,
        onSearchChange = { viewModel.onSearchQueryChange(it) },
        onChatClick = onOpenChat,
        onDeleteChat = { viewModel.onDeleteChat(it) },
        onUndoDelete = { viewModel.onUndoDelete(it) },
        onCommitDelete = { viewModel.onUndoExpired(it) },
        onNewChatClick = onNewChat,
        onRetry = { viewModel.onRetry() },
        onDeleteFailureShown = { viewModel.onDeleteFailureShown() },
    )
}

/**
 * Draws the frame of the Chat History screen from [state]: top bar, search field, "New chat"
 * button, the delete confirmation dialog and the snackbars ("Chat deleted · Undo" while
 * [undoableChat] isn't `null`, and the delete failure). The body is drawn by
 * [ChatHistoryScreenView].
 * Tapping "Delete" on a chat first asks for confirmation; [onDeleteChat] is only called once
 * the user confirms. Apart from that dialog, every user action is passed straight to a callback.
 *
 * @param state What the screen shows.
 * @param undoableChat The chat whose deletion can still be undone; `null` if there is none.
 * @param deleteFailure A chat that could not be deleted, to report in a snackbar; `null` if none.
 * @param onBackClick Called when the user taps the back button.
 * @param onSearchChange Called with the new query, trimmed, once the user stops typing in the
 * search field (debounced) or clears it.
 * @param onChatClick Called with the chat the user tapped, to open it.
 * @param onDeleteChat Called with the chat the user confirmed they want to delete.
 * @param onUndoDelete Called with the chat when the user taps "Undo" in its snackbar.
 * @param onCommitDelete Called with the chat when its snackbar goes away without "Undo" being tapped.
 * @param onNewChatClick Called when the user taps "New chat".
 * @param onRetry Called when the user taps "Retry" after the chats could not be loaded.
 * @param onDeleteFailureShown Called once the snackbar for [deleteFailure] goes away.
 */
@Composable
private fun ChatHistoryScreenContent(
    state: ChatHistoryScreenState,
    undoableChat: ChatSummary?,
    deleteFailure: DeleteChatFailure?,
    onBackClick: () -> Unit,
    onSearchChange: (String) -> Unit,
    onChatClick: (ChatSummary) -> Unit,
    onDeleteChat: (ChatSummary) -> Unit,
    onUndoDelete: (ChatSummary) -> Unit,
    onCommitDelete: (ChatSummary) -> Unit,
    onNewChatClick: () -> Unit,
    onRetry: () -> Unit,
    onDeleteFailureShown: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    UndoDeleteSnackbarEffect(
        undoableChat = undoableChat,
        snackbarHostState = snackbarHostState,
        onUndo = onUndoDelete,
        onUndoExpired = onCommitDelete,
    )
    DeleteFailureSnackbarEffect(
        failure = deleteFailure,
        snackbarHostState = snackbarHostState,
        onShown = onDeleteFailureShown,
    )

    // Only the id is saved, so the dialog survives rotation without ChatSummary being Parcelable
    var chatToDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    DeleteChatConfirmation(
        chatId = chatToDeleteId,
        chats = (state as? ChatHistoryScreenState.Loaded)?.chats.orEmpty(),
        onConfirm = { chat ->
            chatToDeleteId = null
            onDeleteChat(chat)
        },
        onDismiss = { chatToDeleteId = null },
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .glowBackground(LocalAppColors.current)
            .testTag(CHAT_HISTORY_SCREEN_TAG),
        // Without this the Scaffold paints over the glow
        containerColor = Color.Transparent,
        // safeDrawing includes the keyboard: the FAB and the list move up when it opens
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChatHistoryTopBar(onBackClick = onBackClick)
                if (state is ChatHistoryScreenState.Loaded) {
                    // Debounces the typing: the view model only gets the query once the user
                    // pauses. If the field comes back (e.g. after an error), it shows the query
                    ChatSearchField(
                        initialQuery = state.searchQuery,
                        onQueryChange = onSearchChange,
                        matchCount = state.chats.size.takeIf { state.searchQuery.isNotBlank() },
                        modifier = Modifier
                            .widthIn(max = CONTENT_MAX_WIDTH)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        },
        floatingActionButton = {
            if (state is ChatHistoryScreenState.Loaded) {
                NewChatButton(onClick = onNewChatClick)
            }
        },
        snackbarHost = { ChatHistorySnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        ChatHistoryScreenView(
            state = state,
            onChatClick = onChatClick,
            // Only opens the confirmation dialog: the chat is deleted once the user confirms
            onDeleteClick = { chatToDeleteId = it.id },
            onNewChatClick = onNewChatClick,
            onRetry = onRetry,
            contentPadding = innerPadding,
        )
    }
}

//==================================== TESTS/PREVIEWS ====================================//

@Composable
private fun PreviewContent(state: ChatHistoryScreenState, colors: AppColors = DefaultDarkColors) {
    DroidMentorTheme(colors = colors) {
        ChatHistoryScreenContent(
            state = state,
            undoableChat = null,
            deleteFailure = null,
            onBackClick = { },
            onSearchChange = { },
            onChatClick = { },
            onDeleteChat = { },
            onUndoDelete = { },
            onCommitDelete = { },
            onNewChatClick = { },
            onRetry = { },
            onDeleteFailureShown = { },
        )
    }
}

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenErrorPreview() =
    PreviewContent(ChatHistoryScreenState.Error(RecoverablePersistenceException()))

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenNormalPreview() = PreviewContent(previewNormalState)

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenEmptyPreview() = PreviewContent(ChatHistoryScreenState.Empty, PresetThemes[1])

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenLoadingPreview() =
    PreviewContent(ChatHistoryScreenState.Loading)

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenSearchPreview() = PreviewContent(previewSearchState("compose"))

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenNoResultsPreview() = PreviewContent(previewSearchState("elden ring"))

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenLightThemePreview() = PreviewContent(previewNormalState, DefaultLightColors)

@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenVioletThemePreview() = PreviewContent(previewNormalState, PresetThemes[1])

@Preview(showBackground = true, widthDp = 860, heightDp = 400)
@Composable
private fun ChatHistoryScreenLandscapePreview() = PreviewContent(previewNormalState)

// Search, delete and undo work: check it in Interactive Mode.
@Preview(showBackground = true, widthDp = 400, heightDp = 860)
@Composable
private fun ChatHistoryScreenInteractivePreview() {
    DroidMentorTheme(colors = DefaultDarkColors) {
        var chats by remember { mutableStateOf(previewChats) }
        var searchQuery by remember { mutableStateOf("") }
        var undoableChat by remember { mutableStateOf<ChatSummary?>(null) }
        // Searches only the title and the last message, as a preview has no messages
        val shown = chats.filter { it != undoableChat && it.matches(searchQuery) }
        ChatHistoryScreenContent(
            state =
                if (shown.isEmpty() && searchQuery.isBlank()) ChatHistoryScreenState.Empty
                else ChatHistoryScreenState.Loaded(shown, searchQuery),
            undoableChat = undoableChat,
            deleteFailure = null,
            onBackClick = { },
            onSearchChange = { searchQuery = it },
            onChatClick = { },
            onDeleteChat = { chat ->
                undoableChat?.let { chats = chats - it }
                undoableChat = chat
            },
            onUndoDelete = { chat -> if (chat == undoableChat) undoableChat = null },
            onCommitDelete = { chat ->
                if (chat == undoableChat) {
                    chats = chats - chat
                    undoableChat = null
                }
            },
            onNewChatClick = { },
            onRetry = { },
            onDeleteFailureShown = { },
        )
    }
}

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

private val previewNow = System.currentTimeMillis()

private val previewChats = listOf(
    ChatSummary(
        id = 1L,
        title = "LazyColumn recomposition",
        lastMessage = "Now only the new item is composed.",
        lastUpdatedMillis = previewNow - 5 * MINUTE,
        messageCount = 4,
    ),
    ChatSummary(
        id = 2L,
        title = "Estado perdido ao rodar o ecrã",
        lastMessage = "Usa rememberSaveable em vez de remember.",
        lastUpdatedMillis = previewNow - 3 * HOUR,
        messageCount = 6,
    ),
    ChatSummary(
        id = 3L,
        title = null,
        lastMessage = "Qual a diferença entre StateFlow e SharedFlow?",
        lastUpdatedMillis = previewNow - DAY,
        messageCount = 1,
    ),
    ChatSummary(
        id = 4L,
        title = "Temas dinâmicos em Compose",
        lastMessage = "dynamicDarkColorScheme só existe a partir do Android 12.",
        lastUpdatedMillis = previewNow - 4 * DAY,
        messageCount = 12,
    ),
    ChatSummary(
        id = 5L,
        title = "Coroutines e o ciclo de vida",
        lastMessage = "viewModelScope cancela tudo quando o ViewModel é limpo.",
        lastUpdatedMillis = previewNow - 20 * DAY,
        messageCount = 9,
    ),
)

private val previewNormalState = ChatHistoryScreenState.Loaded(chats = previewChats)

/** The state after searching [query] among the preview chats, by title and last message. */
private fun previewSearchState(query: String) =
    ChatHistoryScreenState.Loaded(previewChats.filter { it.matches(query) }, query)