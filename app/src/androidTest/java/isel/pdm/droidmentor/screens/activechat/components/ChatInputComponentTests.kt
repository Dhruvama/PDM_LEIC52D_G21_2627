package isel.pdm.droidmentor.screens.activechat.components

import android.net.Uri
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.string
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of [ChatInputComponent]: typing, sending, attachments, the offline look and edit mode.
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class ChatInputComponentTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    /** How many times each callback was called, and the last text typed. */
    private var typed: String? = null
    private var sendClicks = 0
    private var attachClicks = 0
    private var cameraClicks = 0
    private var removeClicks = 0
    private var cancelEditClicks = 0

    /** Shows the composer with these values; every callback is recorded in the fields above. */
    private fun setComposer(
        text: String = "",
        attachedImage: Uri? = null,
        isInputEnabled: Boolean = true,
        isSendEnabled: Boolean = true,
        isEditing: Boolean = false,
    ) {
        composeTestRule.setContent {
            TestTheme {
                ChatInputComponent(
                    text = text,
                    onTextChange = { typed = it },
                    attachedImage = attachedImage,
                    onRemoveAttachment = { removeClicks++ },
                    isInputEnabled = isInputEnabled,
                    isSendEnabled = isSendEnabled,
                    onAttachClick = { attachClicks++ },
                    onCameraClick = { cameraClicks++ },
                    onSendClick = { sendClicks++ },
                    isEditing = isEditing,
                    onCancelEdit = { cancelEditClicks++ },
                )
            }
        }
    }

    @Test
    fun emptyComposerShowsThePlaceholder() {
        setComposer()

        composeTestRule.onNodeWithText(string(R.string.composer_placeholder)).assertIsDisplayed()
    }

    @Test
    fun composerShowsTheTextItReceives() {
        setComposer(text = "Hello mentor")

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(hasText("Hello mentor"))
        composeTestRule.onNodeWithText(string(R.string.composer_placeholder)).assertDoesNotExist()
    }

    @Test
    fun typingReportsTheNewText() {
        setComposer()

        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).performTextInput("Why recompose?")

        assertEquals("Why recompose?", typed)
    }

    @Test
    fun tappingSendCallsOnSend() {
        setComposer(text = "Hello")

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsEnabled().performClick()

        assertEquals(1, sendClicks)
    }

    @Test
    fun sendIsDisabledWhenItCannotSend() {
        setComposer(isSendEnabled = false)

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled().performClick()

        assertEquals(0, sendClicks)
    }

    @Test
    fun sendButtonHasTheSendDescriptionWhenNotEditing() {
        setComposer()

        composeTestRule.onNodeWithContentDescription(string(R.string.composer_send)).assertExists()
        composeTestRule.onNodeWithContentDescription(string(R.string.composer_resend_edited))
            .assertDoesNotExist()
    }

    @Test
    fun attachAndCameraButtonsCallTheirCallbacks() {
        setComposer()

        composeTestRule.onNodeWithTag(ATTACH_BUTTON_TAG).performClick()
        composeTestRule.onNodeWithTag(CAMERA_BUTTON_TAG).performClick()

        assertEquals(1, attachClicks)
        assertEquals(1, cameraClicks)
    }

    @Test
    fun offlineDisablesTheInputAndShowsTheOfflinePlaceholder() {
        setComposer(isInputEnabled = false, isSendEnabled = false)

        composeTestRule.onNodeWithText(string(R.string.composer_placeholder_offline)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(ATTACH_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(CAMERA_BUTTON_TAG).assertIsNotEnabled()
        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).assertIsNotEnabled()
    }

    @Test
    fun noAttachmentPreviewWithoutAnImage() {
        setComposer()

        composeTestRule.onNodeWithTag(ATTACHMENT_PREVIEW_TAG).assertDoesNotExist()
    }

    @Test
    fun attachedImageShowsThePreviewAndCanBeRemoved() {
        setComposer(attachedImage = Uri.parse("content://test/image"))

        composeTestRule.onNodeWithTag(ATTACHMENT_PREVIEW_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(REMOVE_ATTACHMENT_BUTTON_TAG).performClick()

        assertEquals(1, removeClicks)
    }

    @Test
    fun noEditingHeaderWhenNotEditing() {
        setComposer()

        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(CANCEL_EDIT_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun editingShowsTheHeaderWithItsWarning() {
        setComposer(text = "Edited text", isEditing = true)

        composeTestRule.onNodeWithTag(EDITING_HEADER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.composer_editing_title)).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.composer_editing_warning)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(MESSAGE_INPUT_TAG).assert(hasText("Edited text"))
    }

    @Test
    fun editingShowsTheResendDescriptionOnTheSendButton() {
        setComposer(text = "Edited text", isEditing = true)

        composeTestRule.onNodeWithContentDescription(string(R.string.composer_resend_edited)).assertExists()
        composeTestRule.onNodeWithContentDescription(string(R.string.composer_send)).assertDoesNotExist()
    }

    @Test
    fun tappingCancelInTheEditingHeaderCallsOnCancelEdit() {
        setComposer(text = "Edited text", isEditing = true)

        composeTestRule.onNodeWithTag(CANCEL_EDIT_BUTTON_TAG).performClick()

        assertEquals(1, cancelEditClicks)
        assertEquals(0, sendClicks)
    }

    @Test
    fun sendingAnEditCallsOnSend() {
        setComposer(text = "Edited text", isEditing = true)

        composeTestRule.onNodeWithTag(SEND_BUTTON_TAG).performClick()

        assertEquals(1, sendClicks)
    }
}
