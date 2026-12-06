package isel.pdm.droidmentor.screens.activechat.components
/*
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * UI tests of [OfflineBannerComponent] and [ErrorBannerComponent].
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class StatusBannerComponentsTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var retryClicks = 0
    private var dismissClicks = 0

    private fun setErrorBanner(message: String) {
        composeTestRule.setContent {
            TestTheme {
                ErrorBannerComponent(
                    message = message,
                    onRetryClick = { retryClicks++ },
                    onDismissClick = { dismissClicks++ },
                )
            }
        }
    }

    @Test
    fun offlineBannerShowsItsMessage() {
        composeTestRule.setContent { TestTheme { OfflineBannerComponent() } }

        composeTestRule.onNodeWithTag(OFFLINE_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText(string(R.string.offline_banner_message)).assertIsDisplayed()
    }

    @Test
    fun errorBannerShowsTheMessageAsGiven() {
        setErrorBanner("Too many requests")

        composeTestRule.onNodeWithTag(ERROR_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithText("Too many requests").assertIsDisplayed()
    }

    @Test
    fun errorBannerHasRetryAndDismiss() {
        setErrorBanner("Too many requests")

        composeTestRule.onNodeWithText(string(R.string.error_banner_retry)).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription(string(R.string.error_banner_dismiss)).assertIsDisplayed()
    }

    @Test
    fun retryCallsOnlyOnRetryClick() {
        setErrorBanner("Too many requests")

        composeTestRule.onNodeWithTag(ERROR_RETRY_BUTTON_TAG).performClick()

        assertEquals(1, retryClicks)
        assertEquals(0, dismissClicks)
    }

    @Test
    fun dismissCallsOnlyOnDismissClick() {
        setErrorBanner("Too many requests")

        composeTestRule.onNodeWithTag(ERROR_DISMISS_BUTTON_TAG).performClick()

        assertEquals(0, retryClicks)
        assertEquals(1, dismissClicks)
    }
}
*/