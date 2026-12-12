package io.github.xerootg.gemstone.net

import okhttp3.Dns
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.UnknownHostException
import java.util.Collections
import javax.net.SocketFactory

/**
 * Keeps servers at home reachable while the phone's default route is not the home network: with
 * the router's uplink down, Android carries the internet over mobile data, and a server at a
 * private address would then be tried over mobile data, where it can never answer. Every socket
 * this makes is sent through the local network instead when it connects to an address that can
 * only be there: a private, link-local or unique-local address, or one that only the local
 * network's own name servers knew. Everything else goes the default way.
 */
class LanSocketFactory(
    private val network: NetworkState,
    private val names: LanNames,
    private val local: (InetAddress) -> Boolean = ::onlyLocal,
) : SocketFactory() {
    override fun createSocket(): Socket = Routed()

    override fun createSocket(host: String, port: Int): Socket = Routed().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        Routed().apply { bind(InetSocketAddress(localHost, localPort)); connect(InetSocketAddress(host, port)) }

    override fun createSocket(host: InetAddress, port: Int): Socket = Routed().apply { connect(InetSocketAddress(host, port)) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        Routed().apply { bind(InetSocketAddress(localAddress, localPort)); connect(InetSocketAddress(address, port)) }

    // Bound to its network only now, when the address it goes to is known; a socket can only be
    // bound before it connects.
    private inner class Routed : Socket() {
        override fun connect(endpoint: SocketAddress?, timeout: Int) {
            val address = (endpoint as? InetSocketAddress)?.address
            val route = network.lan
            if (route != null && address != null && (local(address) || names.fromLan(address))) route.bind(this)
            super.connect(endpoint, timeout)
        }
    }
}

/**
 * Name lookups that still find servers at home while the default route is elsewhere: a name the
 * default route's name servers do not know is asked of the local network's, and so is first any
 * name the owner's own servers use ([home]), since a home name server may answer for it with the
 * address inside the home. The addresses found that way are remembered, so the sockets to them
 * go through the local network too.
 */
class LanNames(
    private val network: NetworkState,
    private val home: () -> Set<String> = { emptySet() },
    private val system: Dns = Dns.SYSTEM,
) : Dns {
    // Addresses only the local network gave, kept while the app runs; a few dozen at most.
    private val lanAddresses: MutableSet<InetAddress> = Collections.synchronizedSet(HashSet())

    /** Whether [address] came from the local network's own name servers. */
    fun fromLan(address: InetAddress): Boolean = address in lanAddresses

    override fun lookup(hostname: String): List<InetAddress> {
        val route = network.lan ?: return system.lookup(hostname)
        if (homeName(hostname)) {
            try {
                return remembered(route.lookup(hostname))
            } catch (e: UnknownHostException) {
                // Not known at home after all: the default way may know it.
            }
        }
        return try {
            system.lookup(hostname)
        } catch (e: UnknownHostException) {
            remembered(route.lookup(hostname))
        }
    }

    private fun homeName(host: String): Boolean {
        val name = host.lowercase().trimEnd('.')
        return name in home() || '.' !in name || LOCAL_SUFFIXES.any { name.endsWith(it) }
    }

    private fun remembered(found: List<InetAddress>): List<InetAddress> {
        if (found.isEmpty()) throw UnknownHostException("not found")
        lanAddresses += found
        return found
    }

    private companion object {
        // Names that only ever mean something inside a home network.
        val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home", ".home.arpa", ".internal", ".localdomain")
    }
}

/** Whether [address] can only be on a local network: private, link-local, or a unique-local IPv6 address. */
fun onlyLocal(address: InetAddress): Boolean = when {
    address.isLoopbackAddress -> false
    address.isSiteLocalAddress || address.isLinkLocalAddress -> true
    // fc00::/7, which Java does not count as site-local.
    address is Inet6Address -> (address.address[0].toInt() and 0xfe) == 0xfc
    else -> false
}
