package isel.pdm.droidmentor.adapters.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests of [AndroidConnectivityObserver] on the device, against the system's own view of the
 * network. They do not turn the network off: the offline state of the screens is tested with a
 * fake (see `ActiveChatOfflineTests`), and the real one is in the manual tests checklist.
 *
 * The names have no spaces because they are not allowed in the Android versions below API 30.
 */
@RunWith(AndroidJUnit4::class)
class AndroidConnectivityObserverTests {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Whether the system says the device has validated internet access right now. */
    private fun systemSaysOnline(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork)
        return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    @Test
    fun theFirstValueIsTheCurrentStateOfTheNetwork() = runBlocking {
        val sut = AndroidConnectivityObserver(context)

        val online = withTimeout(TIMEOUT_MILLIS) { sut.isOnline.first() }

        assertEquals(systemSaysOnline(), online)
    }

    @Test
    fun eachCollectorGetsTheCurrentState() = runBlocking {
        val sut = AndroidConnectivityObserver(context)

        val first = withTimeout(TIMEOUT_MILLIS) { sut.isOnline.first() }
        val second = withTimeout(TIMEOUT_MILLIS) { sut.isOnline.first() }

        assertEquals(first, second)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
