package isel.pdm.droidmentor.screens.activechat.components

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.string
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of [ChatTopBarComponent]: the title and the three navigation buttons.
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class ChatTopBarComponentTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var backClicks = 0
    private var historyClicks = 0
    private var settingsClicks = 0

    @Before
    fun setUp() {
        composeTestRule.setContent {
            TestTheme {
                ChatTopBarComponent(
                    title = "LazyColumn keys",
                    onBackClick = { backClicks++ },
                    onHistoryClick = { historyClicks++ },
                    onSettingsClick = { settingsClicks++ },
                )
            }
        }
    }

    @Test
    fun showsTheTitle() {
        composeTestRule.onNodeWithText("LazyColumn keys").assertIsDisplayed()
    }

    @Test
    fun buttonsHaveTheirDescriptions() {
        composeTestRule.onNodeWithContentDescription(string(R.string.chat_top_bar_back)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.chat_top_bar_history)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.chat_top_bar_options)).assertIsDisplayed()
    }

    @Test
    fun backButtonCallsOnlyOnBackClick() {
        composeTestRule.onNodeWithTag(BACK_BUTTON_TAG).performClick()

        assertEquals(listOf(1, 0, 0), listOf(backClicks, historyClicks, settingsClicks))
    }

    @Test
    fun historyButtonCallsOnlyOnHistoryClick() {
        composeTestRule.onNodeWithTag(HISTORY_BUTTON_TAG).performClick()

        assertEquals(listOf(0, 1, 0), listOf(backClicks, historyClicks, settingsClicks))
    }

    @Test
    fun optionsButtonCallsOnlyOnSettingsClick() {
        composeTestRule.onNodeWithTag(OPTIONS_BUTTON_TAG).performClick()

        assertEquals(listOf(0, 0, 1), listOf(backClicks, historyClicks, settingsClicks))
    }
}
