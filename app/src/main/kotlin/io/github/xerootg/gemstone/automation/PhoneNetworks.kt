package io.github.xerootg.gemstone.automation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import okhttp3.Dns
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * [Networks] from the phone's connectivity service, asked afresh for every action so it is
 * never out of date. "No network" is said only when the phone reports none at all, so an action
 * is never turned away while there is a way it could go.
 *
 * A Wi-Fi network's name is read only with location access, which Android asks of any app that
 * reads it, and only while location is switched on; without it the name is null. From Android 12
 * the name comes with the network's own reports, asked for with location included.
 */
class PhoneNetworks(context: Context) : Networks {
    private val context = context.applicationContext
    private val connectivity = this.context.getSystemService(ConnectivityManager::class.java)

    // Wi-Fi names by network, as Android 12 and later report them.
    private val names = ConcurrentHashMap<Network, String>()

    // Asks for the Wi-Fi networks' own reports; see [watchNames].
    private var watch: ConnectivityManager.NetworkCallback? = null

    // Whether location access was there when last looked at, so its arrival is noticed.
    @Volatile private var allowed = canReadNames(this.context)

    init {
        watchNames()
    }

    /**
     * Asks Android 12 and later for every Wi-Fi network's reports, the name included. Asked again
     * once location access is granted, wherever it was granted: reports already sent came without
     * the name, and a new one comes only when the network changes, so asking afresh is what
     * brings the name now.
     */
    @Synchronized
    private fun watchNames() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || connectivity == null) return
        watch?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        names.clear()
        // Every Wi-Fi network, the ones without internet too, which are what matter here.
        val wifi = NetworkRequest.Builder().clearCapabilities().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val callback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val name = wifiName((capabilities.transportInfo as? WifiInfo)?.ssid)
                if (name == null) names.remove(network) else names[network] = name
            }

            override fun onLost(network: Network) {
                names.remove(network)
            }
        }
        watch = callback
        runCatching { connectivity.registerNetworkCallback(wifi, callback) }
    }

    override fun now(): NetNow {
        val service = connectivity ?: return NetNow.UNKNOWN
        return try {
            // The list of every network is the one view that shows a Wi-Fi network Android has
            // stopped using for the internet beside the mobile network it moved to.
            @Suppress("DEPRECATION")
            val all = service.allNetworks.mapNotNull { network -> service.getNetworkCapabilities(network)?.let { network to it } }
            val active = service.activeNetwork
            if (all.isEmpty() && active == null) return NetNow(any = false, wifi = null, key = "none")
            // The Wi-Fi network itself, never a VPN running over it, which reports Wi-Fi as well:
            // its internet is the tunnel's, it has no name, and a request tied to it goes
            // through the tunnel rather than straight onto the home network.
            val wifi = all.firstOrNull { (_, capabilities) ->
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            val wifiNow = wifi?.let { (network, capabilities) ->
                WifiNow(
                    internet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                    name = nameOf(network),
                    binding = Binding { builder -> builder.socketFactory(network.socketFactory).dns(NetworkDns(network)) },
                )
            }
            NetNow(any = true, wifi = wifiNow, key = "$active/${wifi?.first}/${wifiNow?.internet}")
        } catch (e: Exception) {
            // A phone that cannot say is not taken as offline.
            NetNow.UNKNOWN
        }
    }

    private fun nameOf(network: Network): String? {
        val now = canReadNames(context)
        val arrived = now && !allowed
        allowed = now
        if (!now) return null
        if (arrived) watchNames()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return names[network]
        @Suppress("DEPRECATION")
        return wifiName(context.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid)
    }

    companion object {
        /** Whether the launcher may read Wi-Fi names, which takes location access. */
        fun canReadNames(context: Context) = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}

/** Names looked up on one network, so a home server's name is asked of the home network's own resolver. */
private class NetworkDns(private val network: Network) : Dns {
    override fun lookup(hostname: String): List<InetAddress> = network.getAllByName(hostname).toList()
}

/** A Wi-Fi name as Android reports it, without its quotes; null where Android hides it. */
fun wifiName(reported: String?): String? {
    val name = reported?.removeSurrounding("\"") ?: return null
    return name.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
}
