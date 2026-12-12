package isel.pdm.droidmentor.screens.activechat
/*
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.data.fakes.FakeChatRepository
import isel.pdm.droidmentor.data.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.data.fakes.FakeMessageRepository
import isel.pdm.droidmentor.domain.chat.UnknownRateLimitException
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.screens.activechat.components.BACK_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.CANCEL_EDIT_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.EDITING_HEADER_TAG
import isel.pdm.droidmentor.screens.activechat.components.ERROR_BANNER_TAG
import isel.pdm.droidmentor.screens.activechat.components.ERROR_DISMISS_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.ERROR_RETRY_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.HISTORY_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.MENTOR_COPY_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.MENTOR_REGENERATE_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.MESSAGE_INPUT_TAG
import isel.pdm.droidmentor.screens.activechat.components.OFFLINE_BANNER_TAG
import isel.pdm.droidmentor.screens.activechat.components.OPTIONS_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.SEND_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.THINKING_INDICATOR_TAG
import isel.pdm.droidmentor.screens.activechat.components.USER_EDIT_BUTTON_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.milliseconds

/**
 * UI tests of the whole Active Chat screen ([ActiveChatScreen]) with its real
 * [ActiveChatScreenViewModel] and the in-memory fakes: opening a saved chat, sending, edit mode
 * (rewrite), regenerating, errors with retry, offline and the top bar's navigation.
 *
 * The fakes simulate their latency with real delays, so the tests wait for the screen to change
 * with [waitUntil][androidx.compose.ui.test.junit4.ComposeTestRule.waitUntil].
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class ActiveChatScreenTests {

    /** The thinking indicator's avatar animates forever; see [DisableAnimationsRule]. */
    @get:Rule(order = 0)
    val animations = DisableAnimationsRule()

    @get:Rule(order = 1)
    val composeTestRule = createComposeRule()

    private val chatId = 7L
    private val chatTitle = "LazyColumn keys"
    private val savedMessages = listOf(
        userMessage(1, "Why does my list recompose?"),
        mentorMessage(2, "Old answer about keys"),
        userMessage(3, "And with stable keys?"),
        mentorMessage(4, "Old answer about stability"),
    )

    /** The first canned reply of [FakeLlmProviderService]: the reply to the first request. */
    private val firstReply = "Good question! Start small: get it working first, then make it clean. " +
        "What have you tried so far?"

    private val llm = FakeLlmProviderService(latency = 600.milliseconds)
    private val connectivity = SwitchableConnectivity()

    private var titleClicks = 0
    private var historyClicks = 0
    private var settingsClicks = 0

    /** Opens the saved chat, with [savedMessages], in the Active Chat screen. */
    private fun openSavedChat() {
        val chats = FakeChatRepository(
            listOf(ChatSummary(chatId, chatTitle, savedMessages.last().text, 0L, savedMessages.size)),
        )
        val messages = FakeMessageRepository(mapOf(chatId to savedMessages))
        // The fakes are confined to the main thread, so the ViewModel is created there
        val viewModel = composeTestRule.runOnUiThread {
            ActiveChatScreenViewModel(chats, messages, llm, connectivity, initialChatId = chatId)
        }
        composeTestRule.setContent {
            TestTheme {
                ActiveChatScreen(
                    viewModel = viewModel,
                    assembleLogo = false,
                    onTitle = { titleClicks++ },
                    onHistory = { historyClicks++ },
                    onSettings = { settingsClicks++ },
                )
            }
        }
        waitForText(savedMessages.last().text)
    }

    /** Waits until some node shows exactly [text]. */
    private fun waitForText(text: String, timeoutMillis: Long = TIMEOUT_MILLIS) {
        composeTestRule.waitUntil(timeoutMillis) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Waits until no node shows exactly [text]. */
    private fun waitForNoText(text: String) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty()
        }
    }

    /** Waits until there is (or, with [exists] `false`, there isn't) a node with [tag]. */
    private fun waitForTag(tag: String, exists: Boolean = true) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() == exists
        }
    }

    /** Types [text] in the composer, replacing what was there. */
    private fun typeInComposer(text: String) {
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextClearance()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput(text)
    }

    /** Whether the composer holds exactly [text] (`""` when empty, whatever its placeholder). */
    private fun composerHas(text: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(text))

    // ------------------------------------- Opening a chat ------------------------------------- //

    @Test
    fun openingASavedChatShowsItsTitleAndMessages() {
        openSavedChat()

        waitForText(chatTitle)
        composeTestRule.onNodeWithText(chatTitle).assertIsDisplayed()
        savedMessages.forEach { composeTestRule.onNodeWithText(it.text).assertIsDisplayed() }
        composeTestRule.onNodeWithTag(OFFLINE_BANNER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ERROR_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun sendIsDisabledUntilSomethingIsTyped() {
        openSavedChat()

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("Hi")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()
    }

    @Test
    fun blankTextCannotBeSent() {
        openSavedChat()

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("   ")

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
    }

    // ----------------------------------------- Sending ---------------------------------------- //

    @Test
    fun sendingShowsTheMessageThenThinkingThenTheReply() {
        openSavedChat()

        typeInComposer("What about derivedStateOf?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()

        // The composer is emptied at once and the message is shown, waiting for the reply
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas(""))
        waitForText("What about derivedStateOf?")
        waitForTag(THINKING_INDICATOR_TAG)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()

        // The reply arrives, is revealed gradually, and the chat is idle again
        waitForText(firstReply)
        waitForTag(THINKING_INDICATOR_TAG, exists = false)
        composeTestRule.onNodeWithText(firstReply).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG).assertCountEquals(3)
    }

    @Test
    fun theUserCanTypeTheNextMessageWhileWaiting() {
        openSavedChat()
        typeInComposer("First")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()
        waitForTag(THINKING_INDICATOR_TAG)

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("Next")

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas("Next"))
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        waitForText(firstReply)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()
    }

    @Test
    fun suggestionsAreNotShownInASavedChat() {
        openSavedChat()

        composeTestRule.onNodeWithText(string(R.string.suggestion_review_viewmodel)).assertDoesNotExist()
    }

    // ---------------------------------------- Edit mode --------------------------------------- //

    @Test
    fun tappingEditPutsTheMessageInTheComposerInEditMode() {
        openSavedChat()

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[0].performClick()

        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas(savedMessages[0].text))
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(0)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()
    }

    @Test
    fun cancellingTheEditGivesBackTheDraft() {
        openSavedChat()
        typeInComposer("My unfinished draft")

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[1].performClick()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas(savedMessages[2].text))
        composeTestRule.onNodeWithTag(CANCEL_EDIT_BUTTON_TAG).performClick()

        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas("My unfinished draft"))
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(2)
        // Nothing was changed in the chat
        savedMessages.forEach { composeTestRule.onNodeWithText(it.text).assertExists() }
    }

    @Test
    fun clearingTheEditedTextDisablesResending() {
        openSavedChat()
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[0].performClick()

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextClearance()

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertIsDisplayed()
    }

    @Test
    fun sendingAnEditRewritesTheMessageAndReplacesEverythingAfterIt() {
        openSavedChat()

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[0].performClick()
        typeInComposer("Why does my LazyColumn recompose?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()

        // The edited message replaces the original, and every message after it is gone
        waitForText("Why does my LazyColumn recompose?")
        waitForNoText(savedMessages[3].text)
        composeTestRule.onNodeWithText(savedMessages[0].text).assertDoesNotExist()
        composeTestRule.onNodeWithText(savedMessages[1].text).assertDoesNotExist()
        composeTestRule.onNodeWithText(savedMessages[2].text).assertDoesNotExist()
        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertDoesNotExist()

        // A new reply is asked for the edited message
        waitForText(firstReply)
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas(""))
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(1)
        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG).assertCountEquals(1)
    }

    @Test
    fun editingTheLastUserMessageKeepsTheOnesBeforeIt() {
        openSavedChat()

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[1].performClick()
        typeInComposer("And with @Stable classes?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()

        waitForText(firstReply)
        composeTestRule.onNodeWithText(savedMessages[0].text).assertExists()
        composeTestRule.onNodeWithText(savedMessages[1].text).assertExists()
        composeTestRule.onNodeWithText("And with @Stable classes?").assertExists()
        composeTestRule.onNodeWithText(savedMessages[2].text).assertDoesNotExist()
        composeTestRule.onNodeWithText(savedMessages[3].text).assertDoesNotExist()
    }

    @Test
    fun goingOfflineWhileEditingKeepsEditModeAndBlocksResending() {
        openSavedChat()
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[0].performClick()
        typeInComposer("Edited while offline")

        connectivity.online.value = false

        waitForTag(OFFLINE_BANNER_TAG)
        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        savedMessages.forEach { composeTestRule.onNodeWithText(it.text).assertExists() }
    }

    // --------------------------------------- Regenerate --------------------------------------- //

    @Test
    fun regeneratingReplacesThatReplyWithANewOne() {
        openSavedChat()

        composeTestRule.onAllNodesWithTag(MENTOR_REGENERATE_BUTTON_TAG)[1].performClick()

        waitForNoText(savedMessages[3].text)
        waitForText(firstReply)
        composeTestRule.onNodeWithText(savedMessages[1].text).assertExists()
        composeTestRule.onNodeWithText(savedMessages[2].text).assertExists()
        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG).assertCountEquals(2)
    }

    @Test
    fun copyingAMentorMessagePutsItsTextInTheClipboard() {
        openSavedChat()

        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG)[0].performClick()

        composeTestRule.waitUntil(TIMEOUT_MILLIS) { clipboardText() == savedMessages[1].text }
    }

    /** The text in the device's clipboard, read on the main thread. */
    private fun clipboardText(): String? {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return composeTestRule.runOnUiThread {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        }
    }

    // ----------------------------------------- Errors ----------------------------------------- //

    @Test
    fun aServiceFailureShowsTheErrorBannerAndKeepsTheMessage() {
        openSavedChat()
        llm.nextFailure = UnknownRateLimitException()

        typeInComposer("Hello?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()

        waitForTag(ERROR_BANNER_TAG)
        composeTestRule.onNodeWithText(string(R.string.failure_rate_limited)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Hello?").assertExists()
        composeTestRule.onNodeWithTag(THINKING_INDICATOR_TAG).assertDoesNotExist()
    }

    @Test
    fun retryAfterAFailureAsksAgainAndHidesTheBanner() {
        openSavedChat()
        llm.nextFailure = UnknownRateLimitException()
        typeInComposer("Hello?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()
        waitForTag(ERROR_BANNER_TAG)

        composeTestRule.onNodeWithTag(ERROR_RETRY_BUTTON_TAG).performClick()

        waitForTag(ERROR_BANNER_TAG, exists = false)
        waitForText(firstReply)
        // The message was not saved twice
        composeTestRule.onAllNodes(hasText("Hello?")).assertCountEquals(1)
    }

    @Test
    fun dismissingTheErrorHidesTheBanner() {
        openSavedChat()
        llm.nextFailure = UnknownRateLimitException()
        typeInComposer("Hello?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()
        waitForTag(ERROR_BANNER_TAG)

        composeTestRule.onNodeWithTag(ERROR_DISMISS_BUTTON_TAG).performClick()

        composeTestRule.onNodeWithTag(ERROR_BANNER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithText("Hello?").assertExists()
    }

    // ----------------------------------------- Offline ---------------------------------------- //

    @Test
    fun goingOfflineShowsTheBannerAndBlocksSending() {
        openSavedChat()
        typeInComposer("Can I send this?")

        connectivity.online.value = false

        waitForTag(OFFLINE_BANNER_TAG)
        composeTestRule.onNodeWithText(string(R.string.offline_banner_message)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assertIsNotEnabled()
        // The chat can still be read
        savedMessages.forEach { composeTestRule.onNodeWithText(it.text).assertExists() }
    }

    @Test
    fun comingBackOnlineHidesTheBannerAndAllowsSendingAgain() {
        openSavedChat()
        typeInComposer("Can I send this?")
        connectivity.online.value = false
        waitForTag(OFFLINE_BANNER_TAG)

        connectivity.online.value = true

        waitForTag(OFFLINE_BANNER_TAG, exists = false)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(composerHas("Can I send this?"))
    }

    // ----------------------------------------- Top bar ---------------------------------------- //

    @Test
    fun topBarButtonsNavigate() {
        openSavedChat()

        composeTestRule.onNodeWithTag(BACK_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(HISTORY_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(OPTIONS_BUTTON_TAG).performClick()

        assertEquals(listOf(1, 1, 1), listOf(titleClicks, historyClicks, settingsClicks))
    }

    private companion object {
        /** Long enough for the fakes' latency and the reveal of a reply (at most 3 s). */
        const val TIMEOUT_MILLIS = 8_000L
    }
}
*/