package io.github.xerootg.gemstone.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress
import java.net.Socket

/**
 * The phone's network as Android reports it: the default route, and the Wi-Fi or wired network
 * the phone is on, which Android may keep connected without routing through it when it has no
 * way out to the internet. Only listens: it never asks Android to bring a network up or keep
 * one, so it costs nothing while the phone is idle. Read at once when made, so the first
 * request after a start already knows where it stands.
 */
class PhoneNetwork(context: Context) : NetworkState {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    // What Android last said, guarded by this object; callbacks come on its own thread.
    private var default: Network? = null
    private var defaultCaps: NetworkCapabilities? = null
    private val locals = LinkedHashMap<Network, NetworkCapabilities>()

    // Without a way to ask, every call is simply tried.
    private val _reach = MutableStateFlow(if (connectivity == null) Reach.Internet else Reach.None)
    override val reach: StateFlow<Reach> = _reach

    @Volatile
    override var lan: LanRoute? = null
        private set

    init {
        connectivity?.let { manager ->
            synchronized(this) {
                default = manager.activeNetwork
                defaultCaps = default?.let(manager::getNetworkCapabilities)
            }
            settle()
            manager.registerDefaultNetworkCallback(Default())
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
                .build()
            manager.registerNetworkCallback(request, Locals())
        }
    }

    // Works out the reach and the local route again from what Android last said.
    private fun settle() = synchronized(this) {
        val all = listOfNotNull(defaultCaps) + locals.values
        _reach.value = when {
            all.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } -> Reach.Internet
            default != null || locals.isNotEmpty() -> Reach.Local
            else -> Reach.None
        }
        // A VPN as the default route may carry the home network itself; it is left to do so.
        val vpn = defaultCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val home = locals.keys.firstOrNull { it != default }
        lan = if (home != null && !vpn) Route(home) else null
    }

    private class Route(private val network: Network) : LanRoute {
        override fun bind(socket: Socket) = network.bindSocket(socket)

        override fun lookup(host: String): List<InetAddress> = network.getAllByName(host).toList()
    }

    private inner class Default : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            synchronized(this@PhoneNetwork) {
                default = network
                defaultCaps = caps
            }
            settle()
        }

        override fun onLost(network: Network) {
            synchronized(this@PhoneNetwork) {
                // A new default is told with its own capabilities; only the current one going counts.
                if (default != network) return
                default = null
                defaultCaps = null
            }
            settle()
        }
    }

    private inner class Locals : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            synchronized(this@PhoneNetwork) { locals[network] = caps }
            settle()
        }

        override fun onLost(network: Network) {
            synchronized(this@PhoneNetwork) { locals.remove(network) }
            settle()
        }
    }
}
