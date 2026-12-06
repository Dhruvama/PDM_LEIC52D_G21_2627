package isel.pdm.droidmentor.screens.activechat.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.mentorMessage
import isel.pdm.droidmentor.screens.activechat.string
import isel.pdm.droidmentor.screens.activechat.userMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.URI

/**
 * UI tests of the message bubbles ([UserMessageBubbleComponent], [MentorMessageBubbleComponent])
 * and of the code blocks inside the mentor's messages ([CodeBlockComponent] and its dialog).
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class MessageBubbleComponentsTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var editClicks = 0
    private var copyClicks = 0
    private var regenerateClicks = 0

    private fun setUserBubble(message: ChatMessage, canEdit: Boolean = true, isBeingEdited: Boolean = false) {
        composeTestRule.setContent {
            TestTheme {
                UserMessageBubbleComponent(
                    message = message,
                    onEditClick = { editClicks++ },
                    canEdit = canEdit,
                    isBeingEdited = isBeingEdited,
                )
            }
        }
    }

    private fun setMentorBubble(message: ChatMessage) {
        composeTestRule.setContent {
            TestTheme {
                MentorMessageBubbleComponent(
                    message = message,
                    onCopyClick = { copyClicks++ },
                    onRegenerateClick = { regenerateClicks++ },
                )
            }
        }
    }

    // --------------------------------------- User bubble -------------------------------------- //

    @Test
    fun userBubbleShowsTheTextAndTheEditButton() {
        setUserBubble(userMessage(1, "How do keys work?"))

        composeTestRule.onNodeWithText("How do keys work?").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.user_message_edit_description))
            .assertIsDisplayed()
    }

    @Test
    fun tappingEditOnTheUserBubbleCallsOnEditClick() {
        setUserBubble(userMessage(1, "How do keys work?"))

        composeTestRule.onNodeWithTag(USER_EDIT_BUTTON_TAG).performClick()

        assertEquals(1, editClicks)
    }

    @Test
    fun userBubbleWithoutEditHasNoEditButton() {
        setUserBubble(userMessage(1, "How do keys work?"), canEdit = false)

        composeTestRule.onNodeWithTag(USER_EDIT_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun userBubbleBeingEditedStillShowsItsText() {
        setUserBubble(userMessage(1, "How do keys work?"), canEdit = false, isBeingEdited = true)

        composeTestRule.onNodeWithText("How do keys work?").assertIsDisplayed()
    }

    @Test
    fun userBubbleWithAnImageShowsTheImage() {
        setUserBubble(userMessage(1, "Look").copy(imageUri = URI.create("content://test/image")))

        composeTestRule.onNodeWithContentDescription(string(R.string.user_message_attached_image))
            .assertIsDisplayed()
    }

    @Test
    fun userBubbleWithoutAnImageShowsNoImage() {
        setUserBubble(userMessage(1, "Look"))

        composeTestRule.onNodeWithContentDescription(string(R.string.user_message_attached_image))
            .assertDoesNotExist()
    }

    // -------------------------------------- Mentor bubble ------------------------------------- //

    @Test
    fun mentorBubbleShowsTheTextAndItsActions() {
        setMentorBubble(mentorMessage(2, "Use stable keys."))

        composeTestRule.onNodeWithText("Use stable keys.").assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.mentor_message_copy)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.mentor_message_regenerate))
            .assertIsDisplayed()
    }

    @Test
    fun copyAndRegenerateCallTheirCallbacks() {
        setMentorBubble(mentorMessage(2, "Use stable keys."))

        composeTestRule.onNodeWithTag(MENTOR_COPY_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(MENTOR_REGENERATE_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(MENTOR_REGENERATE_BUTTON_TAG).performClick()

        assertEquals(1, copyClicks)
        assertEquals(2, regenerateClicks)
    }

    @Test
    fun plainMentorMessageHasNoCodeBlock() {
        setMentorBubble(mentorMessage(2, "Use stable keys."))

        composeTestRule.onNodeWithTag(EXPAND_CODE_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun codeIsShownInACodeBlockWithoutTheFences() {
        setMentorBubble(mentorMessage(2, codeReply))

        composeTestRule.onNodeWithText("Pass a key:").assertIsDisplayed()
        composeTestRule.onNodeWithText(code).assertIsDisplayed()
        composeTestRule.onNodeWithText("Done.").assertIsDisplayed()
        composeTestRule.onNodeWithText("```", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag(EXPAND_CODE_BUTTON_TAG).assertIsDisplayed()
    }

    @Test
    fun expandingACodeBlockOpensTheDialogAndCloseClosesIt() {
        setMentorBubble(mentorMessage(2, codeReply))
        composeTestRule.onNodeWithTag(EXPANDED_CODE_DIALOG_TAG).assertDoesNotExist()

        composeTestRule.onNodeWithContentDescription(string(R.string.code_block_expand)).performClick()

        composeTestRule.onNodeWithTag(EXPANDED_CODE_DIALOG_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.expanded_code_title)).assertIsDisplayed()

        composeTestRule.onNodeWithTag(CLOSE_EXPANDED_CODE_BUTTON_TAG).performClick()

        composeTestRule.onNodeWithTag(EXPANDED_CODE_DIALOG_TAG).assertDoesNotExist()
    }

    private val code = "items(messages, key = { it.id }) { MessageBubble(it) }"

    private val codeReply = """
        Pass a key:
        ```kotlin
        $code
        ```
        Done.
    """.trimIndent()
}
