package isel.pdm.droidmentor.screens.activechat.components

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.screens.activechat.DisableAnimationsRule
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.mentorMessage
import isel.pdm.droidmentor.screens.activechat.string
import isel.pdm.droidmentor.screens.activechat.userMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of [MessageListComponent]: the welcome of a new chat, the messages and their actions,
 * the thinking indicator and how the list looks in edit mode.
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class MessageListComponentTests {

    /** The welcome's logo and the thinking avatar animate forever; see [DisableAnimationsRule]. */
    @get:Rule(order = 0)
    val animations = DisableAnimationsRule()

    @get:Rule(order = 1)
    val composeTestRule = createComposeRule()

    private val messages = listOf(
        userMessage(1, "First question"),
        mentorMessage(2, "First answer"),
        userMessage(3, "Second question"),
        mentorMessage(4, "Second answer"),
    )

    private var edited: ChatMessage? = null
    private var copied: ChatMessage? = null
    private var regenerated: ChatMessage? = null
    private var suggestion: String? = null

    /** Shows the list with these values; every callback is recorded in the fields above. */
    private fun setList(
        messages: List<ChatMessage> = this.messages,
        isWaitingForReply: Boolean = false,
        editingMessageId: Long? = null,
    ) {
        composeTestRule.setContent {
            TestTheme {
                MessageListComponent(
                    messages = messages,
                    isWaitingForReply = isWaitingForReply,
                    onEditMessage = { edited = it },
                    onCopyMessage = { copied = it },
                    onRegenerateMessage = { regenerated = it },
                    onSuggestionClick = { suggestion = it },
                    editingMessageId = editingMessageId,
                )
            }
        }
    }

    // ----------------------------------- New chat (welcome) ----------------------------------- //

    @Test
    fun emptyChatShowsTheWelcomeWithThreeSuggestions() {
        setList(messages = emptyList())

        composeTestRule.onNodeWithTag(EMPTY_CHAT_WELCOME_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MESSAGE_LIST_TAG).assertDoesNotExist()
        composeTestRule.onAllNodesWithTag(SUGGESTION_CHIP_TAG).assertCountEquals(3)
    }

    @Test
    fun tappingASuggestionReportsItsText() {
        setList(messages = emptyList())
        val text = string(R.string.suggestion_explain_recomposition)

        composeTestRule.onNodeWithText(text).performClick()

        assertEquals(text, suggestion)
    }

    @Test
    fun emptyChatWaitingForTheFirstReplyShowsTheIndicatorInsteadOfTheWelcome() {
        setList(messages = emptyList(), isWaitingForReply = true)

        composeTestRule.onNodeWithTag(EMPTY_CHAT_WELCOME_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(THINKING_INDICATOR_TAG).assertIsDisplayed()
    }

    // ---------------------------------------- Messages ---------------------------------------- //

    @Test
    fun showsEveryMessage() {
        setList()

        composeTestRule.onNodeWithTag(EMPTY_CHAT_WELCOME_TAG).assertDoesNotExist()
        messages.forEach { composeTestRule.onNodeWithText(it.text).assertIsDisplayed() }
    }

    @Test
    fun userMessagesHaveEditAndMentorMessagesHaveCopyAndRegenerate() {
        setList()

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(2)
        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG).assertCountEquals(2)
        composeTestRule.onAllNodesWithTag(MENTOR_REGENERATE_BUTTON_TAG).assertCountEquals(2)
    }

    @Test
    fun tappingEditReportsThatUserMessage() {
        setList()

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG)[1].performClick()

        assertEquals(messages[2], edited)
    }

    @Test
    fun tappingCopyReportsThatMentorMessage() {
        setList()

        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG)[0].performClick()

        assertEquals(messages[1], copied)
        assertNull(regenerated)
    }

    @Test
    fun tappingRegenerateReportsThatMentorMessage() {
        setList()

        composeTestRule.onAllNodesWithTag(MENTOR_REGENERATE_BUTTON_TAG)[1].performClick()

        assertEquals(messages[3], regenerated)
        assertNull(copied)
    }

    @Test
    fun noThinkingIndicatorWhenNotWaiting() {
        setList()

        composeTestRule.onNodeWithTag(THINKING_INDICATOR_TAG).assertDoesNotExist()
    }

    @Test
    fun waitingShowsTheThinkingIndicatorAndHidesEdit() {
        setList(isWaitingForReply = true)

        composeTestRule.onNodeWithTag(THINKING_INDICATOR_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.thinking_indicator_text)).assertIsDisplayed()
        // Editing while a reply is pending would race with it
        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(0)
    }

    // ---------------------------------------- Edit mode --------------------------------------- //

    @Test
    fun editModeHidesEveryEditButton() {
        setList(editingMessageId = 3)

        composeTestRule.onAllNodesWithTag(USER_EDIT_BUTTON_TAG).assertCountEquals(0)
    }

    @Test
    fun editModeStillShowsEveryMessage() {
        // The messages after the edited one are only dimmed until the edit is sent
        setList(editingMessageId = 1)

        messages.forEach { composeTestRule.onNodeWithText(it.text).assertIsDisplayed() }
    }

    @Test
    fun editModeKeepsCopyAndRegenerateOnMentorMessages() {
        setList(editingMessageId = 1)

        composeTestRule.onAllNodesWithTag(MENTOR_COPY_BUTTON_TAG).assertCountEquals(2)
        composeTestRule.onAllNodesWithTag(MENTOR_REGENERATE_BUTTON_TAG).assertCountEquals(2)
    }

    @Test
    fun editModeOfAMessageFarUpScrollsItIntoView() {
        val longChat = (1L..30L).map {
            if (it % 2 == 1L) userMessage(it, "Question $it") else mentorMessage(it, "Answer $it")
        }
        setList(messages = longChat, editingMessageId = 1)

        composeTestRule.onNodeWithText("Question 1").assertIsDisplayed()
    }

    @Test
    fun aLongChatStartsScrolledToTheLastMessage() {
        val longChat = (1L..30L).map {
            if (it % 2 == 1L) userMessage(it, "Question $it") else mentorMessage(it, "Answer $it")
        }
        setList(messages = longChat)

        composeTestRule.onNodeWithText("Answer 30").assertIsDisplayed()
    }
}
