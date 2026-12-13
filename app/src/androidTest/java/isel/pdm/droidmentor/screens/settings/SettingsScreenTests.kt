package isel.pdm.droidmentor.screens.settings

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import isel.pdm.droidmentor.R
import isel.pdm.droidmentor.adapters.datastore.CredentialsRepository
import isel.pdm.droidmentor.adapters.datastore.MentorSettingsRepository
import isel.pdm.droidmentor.adapters.fakes.FakeAppColorsRepository
import isel.pdm.droidmentor.domain.chat.ApiKeyValidator
import isel.pdm.droidmentor.domain.chat.InvalidApiKeyException
import isel.pdm.droidmentor.domain.chat.NoConnectivityException
import isel.pdm.droidmentor.domain.settings.MentorLevel
import isel.pdm.droidmentor.screens.activechat.TestTheme
import isel.pdm.droidmentor.screens.activechat.string
import isel.pdm.droidmentor.screens.settings.components.API_KEY_FIELD_TAG
import isel.pdm.droidmentor.screens.settings.components.MENTOR_COMPONENT_TAG
import isel.pdm.droidmentor.ui.components.ERROR_RETRY_BUTTON_TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * UI tests of the Settings screen ([SettingsScreen]) with its real [SettingsViewModel]: the API
 * key (saving and checking it) and the mentor's settings. The key and the settings are kept in
 * real data stores, over temporary files; the check with Gemini is replaced by [validator].
 *
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class SettingsScreenTests {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val validKey = "AIza-valid-key"

    /** Scope of the test data stores, cancelled after each test. */
    private val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The temporary files of the data stores, deleted after each test. */
    private val files = mutableListOf<File>()

    /** A data store over a new temporary file (DataStore allows a single instance per file). */
    private fun newDataStore(): DataStore<Preferences> {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File(cacheDir, "settings_test_${UUID.randomUUID()}.preferences_pb").also { files += it }
        return PreferenceDataStoreFactory.create(scope = dataStoreScope, produceFile = { file })
    }

    private val credentials = CredentialsRepository(newDataStore())
    private val mentorSettings = MentorSettingsRepository(newDataStore())

    /** Accepts only [validKey]. Replaced by the tests that need another answer. */
    private var validator = ApiKeyValidator { key -> if (key != validKey) throw InvalidApiKeyException() }

    @After
    fun tearDown() {
        dataStoreScope.cancel()
        files.forEach { it.delete() }
    }

    /** Creates an [ApiKeyValidator] from [check], so each test can say how Gemini answers. */
    private fun ApiKeyValidator(check: suspend (String) -> Unit) = object : ApiKeyValidator {
        override suspend fun validate(apiKey: String) = check(apiKey)
    }

    /** Shows the Settings screen with a real ViewModel over the test repositories. */
    private fun showScreen() {
        val viewModel = SettingsViewModel(
            colorsRepository = FakeAppColorsRepository(),
            mentorSettingsRepository = mentorSettings,
            credentialsRepository = credentials,
            apiKeyValidator = validator,
        )
        composeTestRule.setContent {
            TestTheme {
                SettingsScreen(viewModel = viewModel, onGetApiKey = { }, onBack = { })
            }
        }
    }

    /** Waits until some node shows [text]. Long enough for the debounce of the key check. */
    private fun waitForText(text: String) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) {
            composeTestRule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Waits until [condition], read from the repositories, holds. */
    private fun waitUntilSaved(condition: suspend () -> Boolean) {
        composeTestRule.waitUntil(TIMEOUT_MILLIS) { runBlocking { condition() } }
    }

    /** Types [key] in the API key field. */
    private fun typeKey(key: String) {
        composeTestRule.onNodeWithTag(API_KEY_FIELD_TAG).performScrollTo().performTextInput(key)
    }

    // ------------------------------------------ API key ----------------------------------------- //

    @Test
    fun typingAValidKeySavesItAndShowsItWasAccepted() {
        showScreen()

        typeKey(validKey)

        waitForText(string(R.string.key_validation_valid))
        waitUntilSaved { credentials.apiKey.first() == validKey }
    }

    @Test
    fun typingAnInvalidKeyShowsItWasRejectedButKeepsIt() {
        showScreen()

        typeKey("AIza-wrong-key")

        waitForText(string(R.string.key_validation_failure_invalid_key))
        // Saved anyway: the check may only have failed because the device was offline
        waitUntilSaved { credentials.apiKey.first() == "AIza-wrong-key" }
    }

    @Test
    fun aKeyThatCannotBeCheckedShowsTheConnectionMessage() {
        validator = ApiKeyValidator { throw NoConnectivityException() }
        showScreen()

        typeKey(validKey)

        waitForText(string(R.string.key_validation_failure_no_connection))
    }

    @Test
    fun theCheckCanBeRepeatedAfterAFailure() {
        var online = false
        validator = ApiKeyValidator { if (!online) throw NoConnectivityException() }
        showScreen()
        typeKey(validKey)
        waitForText(string(R.string.key_validation_failure_no_connection))

        online = true
        // After a failure, the check is repeated with the "Retry" of the error banner
        composeTestRule.onNodeWithTag(ERROR_RETRY_BUTTON_TAG).performScrollTo().performClick()

        waitForText(string(R.string.key_validation_valid))
    }

    // ------------------------------------------ Mentor ------------------------------------------ //

    @Test
    fun choosingALevelSavesIt() {
        showScreen()

        composeTestRule.onNodeWithText(string(R.string.settings_level_senior)).performScrollTo().performClick()

        waitUntilSaved { mentorSettings.settings.first().level == MentorLevel.SENIOR }
    }

    @Test
    fun turningOnShortAnswersSavesIt() {
        showScreen()
        // The mentor's card has two switches: code examples, then short answers
        val mentorSwitches = composeTestRule.onAllNodes(
            isToggleable() and hasAnyAncestor(hasTestTag(MENTOR_COMPONENT_TAG))
        )

        mentorSwitches[1].performScrollTo().performClick()

        waitUntilSaved { mentorSettings.settings.first().shortAnswers }
        assertEquals(true, runBlocking { mentorSettings.settings.first().codeExamples })
    }

    private companion object {
        /** Long enough for the debounce of the key check (0.8 s) and the writes. */
        const val TIMEOUT_MILLIS = 5_000L
    }
}
