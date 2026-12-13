package isel.pdm.droidmentor.screens.chathistory

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.domain.RecoverablePersistenceException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.screens.activechat.DisableAnimationsRule
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.string
import isel.pdm.droidmentor.screens.chathistory.components.CHAT_HISTORY_ITEM_TAG
import isel.pdm.droidmentor.screens.chathistory.components.CHAT_SEARCH_FIELD_TAG
import isel.pdm.droidmentor.screens.chathistory.components.DELETE_CHAT_CONFIRM_TAG
import isel.pdm.droidmentor.screens.chathistory.components.DELETE_CHAT_DIALOG_TAG
import isel.pdm.droidmentor.screens.chathistory.components.LOAD_ERROR_RETRY_TAG
import isel.pdm.droidmentor.screens.chathistory.components.LOAD_ERROR_TAG
import isel.pdm.droidmentor.screens.chathistory.components.NEW_CHAT_BUTTON_TAG
import isel.pdm.droidmentor.screens.chathistory.components.NO_RESULTS_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of the Chat History screen: first its stateless body ([ChatHistoryScreenView]) in each
 * state, then the whole screen ([ChatHistoryScreen]) with its real [ChatHistoryScreenViewModel]
 * and the in-memory [FakeChatRepository] (search and delete).
 *
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class ChatHistoryScreenTests {

    /** The empty history's illustration animates forever; see [DisableAnimationsRule]. */
    @get:Rule(order = 0)
    val animations = DisableAnimationsRule()

    @get:Rule(order = 1)
    val composeTestRule = createComposeRule()

    private val coroutines = ChatSummary(1L, "Coroutines basics", "launch vs async", 3_000L, 4)
    private val room = ChatSummary(2L, "Room with Flow", "DAOs can return Flow", 2_000L, 2)
    private val untitled = ChatSummary(3L, null, "How do I use LazyColumn?", 1_000L, 1)

    private var chatClicks = mutableListOf<ChatSummary>()
    private var newChatClicks = 0
    private var retryClicks = 0

    /** Scope that outlives the screen, as the application's (used by the ViewModel to delete). */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = applicationScope.cancel()

    /** Shows the stateless body of the screen in the given [state]. */
    private fun showView(state: ChatHistoryScreenState) {
        composeTestRule.setContent {
            TestTheme {
                ChatHistoryScreenView(
                    state = state,
                    onChatClick = { chatClicks += it },
                    onDeleteClick = { },
                    onNewChatClick = { newChatClicks++ },
                    onRetry = { retryClicks++ },
                )
            }
        }
    }

    /** Shows the whole screen with a real ViewModel over the given saved [chats]. */
    private fun showScreen(chats: List<ChatSummary>) {
        // The fake is confined to the main thread, so the ViewModel is created there
        val viewModel = composeTestRule.runOnUiThread {
            ChatHistoryScreenViewModel(FakeChatRepository(chats), SavedStateHandle(), applicationScope)
        }
        composeTestRule.setContent {
            TestTheme {
                ChatHistoryScreen(
                    viewModel = viewModel,
                    onBack = { },
                    onOpenChat = { chatClicks += it },
                    onNewChat = { newChatClicks++ },
                )
            }
        }
    }

    /** The description of the delete button of [chat], in the device's language. */
    private fun deleteDescription(chat: ChatSummary): String =
        InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.chat_history_delete, chat.title ?: string(R.string.new_chat))

    /** Waits until some node shows [text] (the fake repository has a real latency). */
    private fun waitForText(text: String, exists: Boolean = true) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() == exists
        }
    }

    // ------------------------------------ States of the body ----------------------------------- //

    @Test
    fun loadingShowsTheProgressIndicator() {
        showView(ChatHistoryScreenState.Loading)

        composeTestRule.onNodeWithTag(CHAT_HISTORY_LOADING_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(CHAT_HISTORY_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun loadedShowsEveryChat() {
        showView(ChatHistoryScreenState.Loaded(listOf(coroutines, room, untitled)))

        composeTestRule.onAllNodesWithTag(CHAT_HISTORY_ITEM_TAG).assertCountEquals(3)
        composeTestRule.onNodeWithText(coroutines.title!!).assertIsDisplayed()
        composeTestRule.onNodeWithText(room.title!!).assertIsDisplayed()
    }

    @Test
    fun aChatWithoutTitleShowsNewChat() {
        showView(ChatHistoryScreenState.Loaded(listOf(untitled)))

        composeTestRule.onNodeWithText(string(R.string.new_chat), useUnmergedTree = true).assertExists()
    }

    @Test
    fun tappingAChatOpensIt() {
        showView(ChatHistoryScreenState.Loaded(listOf(coroutines, room)))

        composeTestRule.onNodeWithText(room.title!!).performClick()

        assertEquals(listOf(room), chatClicks)
    }

    @Test
    fun aSearchWithoutMatchesShowsNoResults() {
        showView(ChatHistoryScreenState.Loaded(chats = emptyList(), searchQuery = "elden ring"))

        composeTestRule.onNodeWithTag(NO_RESULTS_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(CHAT_HISTORY_LIST_TAG).assertDoesNotExist()
    }

    @Test
    fun anErrorShowsItAndRetryAsksAgain() {
        showView(ChatHistoryScreenState.Error(RecoverablePersistenceException()))

        composeTestRule.onNodeWithTag(LOAD_ERROR_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.chat_history_load_error)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(LOAD_ERROR_RETRY_TAG).performClick()

        assertEquals(1, retryClicks)
    }

    // ---------------------------------- Whole screen + ViewModel -------------------------------- //

    @Test
    fun theSavedChatsAreListed() {
        showScreen(listOf(coroutines, room))

        waitForText(coroutines.title!!)
        composeTestRule.onAllNodesWithTag(CHAT_HISTORY_ITEM_TAG).assertCountEquals(2)
    }

    @Test
    fun newChatButtonStartsANewChat() {
        showScreen(listOf(coroutines))
        waitForText(coroutines.title!!)

        composeTestRule.onNodeWithTag(NEW_CHAT_BUTTON_TAG).performClick()

        assertEquals(1, newChatClicks)
    }

    @Test
    fun searchingShowsOnlyTheMatchingChats() {
        showScreen(listOf(coroutines, room))
        waitForText(coroutines.title!!)

        composeTestRule.onNodeWithTag(CHAT_SEARCH_FIELD_TAG).performTextInput("room")

        // The field is debounced, so the list only changes once the user stops typing
        waitForText(coroutines.title!!, exists = false)
        composeTestRule.onNodeWithText(room.title!!).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(CHAT_HISTORY_ITEM_TAG).assertCountEquals(1)
    }

    @Test
    fun deletingAChatAsksForConfirmationAndRemovesIt() {
        showScreen(listOf(coroutines, room))
        waitForText(room.title!!)

        composeTestRule
            .onNodeWithContentDescription(deleteDescription(room))
            .performClick()
        composeTestRule.onNodeWithTag(DELETE_CHAT_DIALOG_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(DELETE_CHAT_CONFIRM_TAG).performClick()

        waitForText(room.title!!, exists = false)
        composeTestRule.onNodeWithText(coroutines.title!!).assertIsDisplayed()
        waitForText(string(R.string.chat_history_chat_deleted))
    }

    @Test
    fun cancellingTheDeletionKeepsTheChat() {
        showScreen(listOf(coroutines, room))
        waitForText(room.title!!)

        composeTestRule
            .onNodeWithContentDescription(deleteDescription(room))
            .performClick()
        composeTestRule.onNodeWithText(string(R.string.chat_history_delete_dialog_cancel)).performClick()

        composeTestRule.onNodeWithTag(DELETE_CHAT_DIALOG_TAG).assertDoesNotExist()
        composeTestRule.onAllNodesWithTag(CHAT_HISTORY_ITEM_TAG).assertCountEquals(2)
    }

    @Test
    fun undoingADeletionBringsTheChatBack() {
        showScreen(listOf(coroutines, room))
        waitForText(room.title!!)
        composeTestRule
            .onNodeWithContentDescription(deleteDescription(room))
            .performClick()
        composeTestRule.onNodeWithTag(DELETE_CHAT_CONFIRM_TAG).performClick()
        waitForText(string(R.string.chat_history_undo))

        composeTestRule.onNodeWithText(string(R.string.chat_history_undo)).performClick()

        waitForText(room.title!!)
        composeTestRule.onAllNodesWithTag(CHAT_HISTORY_ITEM_TAG).assertCountEquals(2)
    }

    private companion object {
        /** Long enough for the fake's latency and the search's debounce. */
        const val TIMEOUT_MILLIS = 5_000L
    }
}
