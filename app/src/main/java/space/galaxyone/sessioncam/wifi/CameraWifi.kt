package space.galaxyone.sessioncam.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Joins the camera's own access point and binds this app's traffic to it.
 *
 * The camera network has no internet, so without binding Android keeps routing
 * requests over mobile data and 10.5.5.9 is unreachable. bindProcessToNetwork()
 * fixes that for the whole app (HTTP, the UDP keep-alive and libVLC's socket).
 *
 * Android shows a system "connect to device" dialog the first time.
 */
class CameraWifi(context: Context, private val log: (String) -> Unit) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var callback: ConnectivityManager.NetworkCallback? = null

    private val _network = MutableStateFlow<Network?>(null)
    val network: StateFlow<Network?> = _network.asStateFlow()

    private var pending: CompletableDeferred<Boolean>? = null

    /** Asks Android to join the network. The result completes with whether that worked. */
    fun connect(ssid: String, passphrase: String): Deferred<Boolean> {
        disconnect()
        val joined = CompletableDeferred<Boolean>()
        pending = joined
        val specifier = WifiNetworkSpecifier.Builder()
            .setSsid(ssid)
            .setWpa2Passphrase(passphrase)
            .build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                cm.bindProcessToNetwork(network)
                _network.value = network
                log("Wi-Fi: joined $ssid, traffic bound to camera")
                joined.complete(true)
            }

            override fun onLost(network: Network) {
                cm.bindProcessToNetwork(null)
                _network.value = null
                log("Wi-Fi: lost camera network")
            }

            override fun onUnavailable() {
                _network.value = null
                log("Wi-Fi: couldn't join $ssid (wrong password, camera Wi-Fi off, or dialog dismissed)")
                joined.complete(false)
            }
        }
        callback = cb
        log("Wi-Fi: requesting $ssid…")
        cm.requestNetwork(request, cb, 30_000)
        return joined
    }

    fun disconnect() {
        pending?.complete(false)
        pending = null
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        cm.bindProcessToNetwork(null)
        _network.value = null
    }
}
