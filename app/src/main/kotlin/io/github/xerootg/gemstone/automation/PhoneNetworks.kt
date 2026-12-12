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

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && connectivity != null) {
            // Every Wi-Fi network, the ones without internet too, which are what matter here.
            val wifi = NetworkRequest.Builder().clearCapabilities().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
            val watch = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val name = wifiName((capabilities.transportInfo as? WifiInfo)?.ssid)
                    if (name == null) names.remove(network) else names[network] = name
                }

                override fun onLost(network: Network) {
                    names.remove(network)
                }
            }
            runCatching { connectivity.registerNetworkCallback(wifi, watch) }
        }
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
            val wifi = all.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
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
        if (!canReadNames(context)) return null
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
