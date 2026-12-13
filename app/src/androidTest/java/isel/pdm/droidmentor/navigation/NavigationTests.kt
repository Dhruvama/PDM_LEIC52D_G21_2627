package isel.pdm.droidmentor.navigation

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.edit
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.adapters.datastore.sessionDataStore
import isel.pdm.droidmentor.screens.activechat.ACTIVE_CHAT_SCREEN_TAG
import isel.pdm.droidmentor.screens.activechat.DisableAnimationsRule
import isel.pdm.droidmentor.screens.activechat.components.BACK_BUTTON_TAG
import isel.pdm.droidmentor.screens.activechat.string
import isel.pdm.droidmentor.screens.chathistory.CHAT_HISTORY_SCREEN_TAG
import isel.pdm.droidmentor.screens.settings.components.GEMINI_CONFIG_COMPONENT_TAG
import isel.pdm.droidmentor.screens.titlescreen.TitleActivity
import isel.pdm.droidmentor.screens.titlescreen.components.ABOUT_BUTTON_TAG
import isel.pdm.droidmentor.screens.titlescreen.components.SETTINGS_BUTTON_TAG
import isel.pdm.droidmentor.screens.titlescreen.components.START_CHAT_BUTTON_TAG
import isel.pdm.droidmentor.screens.titlescreen.components.TITLE_HISTORY_BUTTON_TAG
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/**
 * Navigation tests of the real app, from the Title screen ([TitleActivity]) to each screen and
 * back.
 *
 * The app starts on the Title only when no chat is remembered, so [ForgetActiveChatRule] forgets
 * it before the Title is launched. The screens are found by their test tags: the compose rule
 * sees the screens of every activity of the app, not only the Title's.
 *
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class NavigationTests {

    /** The Title's logo and the welcome's logo animate; see [DisableAnimationsRule]. */
    @get:Rule(order = 0)
    val animations = DisableAnimationsRule()

    @get:Rule(order = 1)
    val forgetActiveChat = ForgetActiveChatRule()

    @get:Rule(order = 2)
    val composeTestRule = createAndroidComposeRule<TitleActivity>()

    /** Waits until there is (or, with [exists] `false`, there isn't) a node with [tag]. */
    private fun waitForTag(tag: String, exists: Boolean = true) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() == exists
        }
    }

    /** Waits until there is (or, with [exists] `false`, there isn't) a node showing [text]. */
    private fun waitForText(text: String, exists: Boolean = true) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() == exists
        }
    }

    /** Waits for the Title screen, shown once it decides that there is no chat to reopen. */
    private fun waitForTitle() = waitForTag(START_CHAT_BUTTON_TAG)

    @Test
    fun withoutARememberedChatTheAppStartsOnTheTitle() {
        waitForTitle()

        composeTestRule.onNodeWithTag(ACTIVE_CHAT_SCREEN_TAG).assertDoesNotExist()
    }

    @Test
    fun titleOpensTheHistoryAndBackReturns() {
        waitForTitle()

        composeTestRule.onNodeWithTag(TITLE_HISTORY_BUTTON_TAG).performClick()
        waitForTag(CHAT_HISTORY_SCREEN_TAG)

        Espresso.pressBack()
        waitForTag(CHAT_HISTORY_SCREEN_TAG, exists = false)
        waitForTitle()
    }

    @Test
    fun titleOpensTheSettingsAndBackReturns() {
        waitForTitle()

        composeTestRule.onNodeWithTag(SETTINGS_BUTTON_TAG).performClick()
        waitForTag(GEMINI_CONFIG_COMPONENT_TAG)

        Espresso.pressBack()
        waitForTag(GEMINI_CONFIG_COMPONENT_TAG, exists = false)
        waitForTitle()
    }

    @Test
    fun titleOpensTheAboutAndBackReturns() {
        waitForTitle()
        val aboutSubtitle = string(R.string.about_header_subtitle)

        composeTestRule.onNodeWithTag(ABOUT_BUTTON_TAG).performClick()
        waitForText(aboutSubtitle)

        Espresso.pressBack()
        waitForText(aboutSubtitle, exists = false)
        waitForTitle()
    }

    @Test
    fun titleStartsANewChatAndItsBackButtonReturns() {
        waitForTitle()

        composeTestRule.onNodeWithTag(START_CHAT_BUTTON_TAG).performClick()
        waitForTag(ACTIVE_CHAT_SCREEN_TAG)

        composeTestRule.onNodeWithTag(BACK_BUTTON_TAG).performClick()
        waitForTag(ACTIVE_CHAT_SCREEN_TAG, exists = false)
        waitForTitle()
    }

    private companion object {
        /** Long enough for an activity to start and read its data. */
        const val TIMEOUT_MILLIS = 10_000L
    }
}

/**
 * Forgets the app's last active chat before each test, so that the app starts on the Title
 * screen instead of reopening a chat left open by the user or by another test.
 */
class ForgetActiveChatRule : TestWatcher() {
    override fun starting(description: Description) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        runBlocking { context.sessionDataStore.edit { it.clear() } }
    }
}
