package isel.pdm.droidmentor.screens.activechat

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.adapters.fakes.FakeChatRepository
import isel.pdm.droidmentor.adapters.fakes.FakeImageStore
import isel.pdm.droidmentor.adapters.fakes.FakeLlmProviderService
import isel.pdm.droidmentor.adapters.fakes.FakeMessageRepository
import isel.pdm.droidmentor.domain.history.ChatSummary
import isel.pdm.droidmentor.replies.ReplyStreamer
import isel.pdm.droidmentor.screens.activechat.components.ATTACH_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.CAMERA_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.components.MESSAGE_INPUT_TAG
import isel.pdm.droidmentor.screens.activechat.components.SEND_BUTTON_TAG
import isel.pdm.droidmentor.ui.components.OFFLINE_BANNER_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of the offline state of the Active Chat ([ActiveChatScreen]), with its real
 * [ActiveChatScreenViewModel], the in-memory fakes and a [SwitchableConnectivity] that the tests
 * turn on and off: the saved chat can still be read, but nothing can be sent.
 *
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class ActiveChatOfflineTests {

    /** The welcome's logo and the thinking indicator animate forever; see [DisableAnimationsRule]. */
    @get:Rule(order = 0)
    val animations = DisableAnimationsRule()

    @get:Rule(order = 1)
    val composeTestRule = createComposeRule()

    private val chatId = 7L
    private val savedMessages = listOf(
        userMessage(1, "Why does my list recompose?"),
        mentorMessage(2, "Because the items have no stable keys."),
    )

    private val connectivity = SwitchableConnectivity()

    /** Scope that outlives the screen, as the application's (where the replies run). */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After
    fun tearDown() = applicationScope.cancel()

    /** Opens the saved chat, with [savedMessages], with the device [online] or not. */
    private fun openSavedChat(online: Boolean) {
        connectivity.online.value = online
        val chats = FakeChatRepository(
            listOf(ChatSummary(chatId, "List keys", savedMessages.last().text, 0L, savedMessages.size)),
        )
        val messages = FakeMessageRepository(mapOf(chatId to savedMessages))
        // The fakes are confined to the main thread, so the ViewModel is created there
        val viewModel = composeTestRule.runOnUiThread {
            ActiveChatScreenViewModel(
                chatRepository = chats,
                messageRepository = messages,
                replyStreamer = ReplyStreamer(FakeLlmProviderService(), messages, applicationScope),
                connectivityObserver = connectivity,
                imageStore = FakeImageStore(),
                savedState = SavedStateHandle(),
                initialChatId = chatId,
            )
        }
        composeTestRule.setContent {
            TestTheme {
                ActiveChatScreen(
                    viewModel = viewModel,
                    assembleLogo = false,
                    onTitle = { },
                    onHistory = { },
                    onSettings = { },
                    onAttach = { },
                    onCamera = { },
                )
            }
        }
        waitForText(savedMessages.last().text)
    }

    /** Waits until some node shows exactly [text] (the fakes have a real latency). */
    private fun waitForText(text: String) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Waits until there is (or, with [exists] `false`, there isn't) a node with [tag]. */
    private fun waitForTag(tag: String, exists: Boolean = true) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() == exists
        }
    }

    @Test
    fun openingAChatOfflineShowsTheBannerAndTheWholeChat() {
        openSavedChat(online = false)

        waitForTag(OFFLINE_BANNER_TAG)
        composeTestRule.onNodeWithText(string(R.string.offline_banner_message)).assertIsDisplayed()
        savedMessages.forEach { composeTestRule.onNodeWithText(it.text).assertExists() }
    }

    @Test
    fun offlineNothingCanBeWrittenAttachedOrSent() {
        openSavedChat(online = false)
        waitForTag(OFFLINE_BANNER_TAG)

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(ATTACH_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(CAMERA_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithText(string(R.string.composer_placeholder_offline), useUnmergedTree = true)
            .assertExists()
    }

    @Test
    fun onlineThereIsNoBanner() {
        openSavedChat(online = true)

        composeTestRule.onNodeWithTag(OFFLINE_BANNER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assertIsEnabled()
    }

    @Test
    fun goingOfflineWhileTypingShowsTheBannerAndBlocksSending() {
        openSavedChat(online = true)
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("Can I send this?")
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()

        connectivity.online.value = false

        waitForTag(OFFLINE_BANNER_TAG)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assertIsNotEnabled()
    }

    @Test
    fun comingBackOnlineHidesTheBannerAndAllowsSendingAgain() {
        openSavedChat(online = true)
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("Can I send this?")
        connectivity.online.value = false
        waitForTag(OFFLINE_BANNER_TAG)

        connectivity.online.value = true

        waitForTag(OFFLINE_BANNER_TAG, exists = false)
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled()
        // What was typed before going offline is kept
        composeTestRule.onNodeWithText("Can I send this?").assertExists()
    }

    private companion object {
        /** Long enough for the latency of the fakes. */
        const val TIMEOUT_MILLIS = 5_000L
    }
}
