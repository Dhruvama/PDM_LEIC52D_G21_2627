package isel.pdm.droidmentor.adapters.connectivity

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import isel.pdm.droidmentor.buildLogTag
import isel.pdm.droidmentor.domain.connectivity.ConnectivityObserver
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * [ConnectivityObserver] backed by Android's [ConnectivityManager].
 *
 * The device is considered online only when a network has *validated* internet access
 * ([NetworkCapabilities.NET_CAPABILITY_VALIDATED]): being connected to a Wi-Fi network is not
 * enough, since it may have no internet (e.g. a captive portal).
 *
 * [isOnline] is a cold flow: each collector registers its own [ConnectivityManager.NetworkCallback],
 * which is unregistered when its collection is canceled (e.g. when the screen goes away).
 *
 * @param context Used only to get the [ConnectivityManager].
 */
class AndroidConnectivityObserver(context: Context) : ConnectivityObserver {

    private val logTag = buildLogTag(this::class.java.simpleName)

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    /**
     * Emits the current state at once, then every change of it, while collected.
     * Repeated values are dropped, so each emission is an actual change.
     */
    override val isOnline: Flow<Boolean> = callbackFlow {
        trySend(isCurrentlyOnline())
        val callback = createNetworkCallback(onStatusChange = { trySend(it) })
        registerCallback(callback)
        awaitClose { unregisterCallback(callback) }
    }.distinctUntilChanged()

    //-----------------------------------------------------------------------------------------------------------------------//
    //-------------------------------------------------- SUPPORT FUNCTIONS --------------------------------------------------//
    //-----------------------------------------------------------------------------------------------------------------------//

    /** Whether the currently active network, if any, has validated internet access. */
    private fun isCurrentlyOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork
        return connectivityManager.getNetworkCapabilities(activeNetwork).hasValidatedInternet()
    }

    /**
     * Creates the callback that reports every change in connectivity to [onStatusChange]:
     * `true` when a network becomes available or gains validated internet access, `false` when
     * it is lost or loses that access.
     */
    private fun createNetworkCallback(onStatusChange: (Boolean) -> Unit) =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                onStatusChange(true)
            }

            override fun onLost(network: Network) {
                onStatusChange(false)
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                onStatusChange(capabilities.hasValidatedInternet())
            }
        }

    /** Starts observing the networks that offer internet, reporting their changes to [callback]. */
    private fun registerCallback(callback: ConnectivityManager.NetworkCallback) {
        Log.v(logTag, "registering network callback")
        connectivityManager.registerNetworkCallback(internetRequest(), callback)
    }

    /** Stops observing the networks, once the flow's collection is canceled. */
    private fun unregisterCallback(callback: ConnectivityManager.NetworkCallback) {
        Log.v(logTag, "unregistering network callback")
        connectivityManager.unregisterNetworkCallback(callback)
    }

    /** The request matching every network that claims to offer internet access. */
    private fun internetRequest(): NetworkRequest =
        NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
}

/** Whether these capabilities include validated internet access; `false` if there are none. */
private fun NetworkCapabilities?.hasValidatedInternet(): Boolean =
    this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
