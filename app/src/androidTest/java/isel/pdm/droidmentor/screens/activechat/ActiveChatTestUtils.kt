package isel.pdm.droidmentor.screens.activechat

import android.os.ParcelFileDescriptor
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.test.platform.app.InstrumentationRegistry
import isel.pdm.droidmentor.domain.chat.Author
import isel.pdm.droidmentor.domain.chat.ChatMessage
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import isel.pdm.droidmentor.ui.theme.DefaultDarkColors
import isel.pdm.droidmentor.ui.theme.DroidMentorTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * The string with the given [id] in the device's language, so the UI tests pass whatever the
 * locale of the emulator (PT or EN).
 */
fun string(@StringRes id: Int): String =
    InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

/** The app theme with fixed colors, so the tests don't depend on the device's dynamic colors. */
@Composable
fun TestTheme(content: @Composable () -> Unit) {
    DroidMentorTheme(colors = DefaultDarkColors, content = content)
}

/** A connectivity that the test switches on and off with [online]. Starts online. */
class SwitchableConnectivity(online: Boolean = true) : ConnectivityObserver {
    val online = MutableStateFlow(online)
    override val isOnline: Flow<Boolean> = this.online
}

/**
 * Turns the system animations off during each test, and restores the previous value after it.
 *
 * The mentor's avatar (while thinking) and the welcome's logo draw a new frame forever, so
 * Compose would never be idle and every test that shows them would time out. With the
 * animations off, both are shown still (the app's own "reduced motion" behavior), which is
 * also what Android recommends for UI tests.
 */
class DisableAnimationsRule : TestWatcher() {
    private var previousScale: String? = null

    override fun starting(description: Description) {
        previousScale = shell("settings get global $ANIMATOR_SCALE").trim()
            .takeUnless { it.isEmpty() || it == "null" }
        shell("settings put global $ANIMATOR_SCALE 0")
    }

    override fun finished(description: Description) {
        val previous = previousScale
        if (previous == null) shell("settings delete global $ANIMATOR_SCALE")
        else shell("settings put global $ANIMATOR_SCALE $previous")
    }

    /** Runs [command] as the shell user and waits for it, returning what it printed. */
    private fun shell(command: String): String {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
    }

    private companion object {
        const val ANIMATOR_SCALE = "animator_duration_scale"
    }
}

/** A user message with the given [id] and [text]. */
fun userMessage(id: Long, text: String) = ChatMessage(id = id, author = Author.USER, text = text)

/** A mentor message with the given [id] and [text]. */
fun mentorMessage(id: Long, text: String) = ChatMessage(id = id, author = Author.MENTOR, text = text)
