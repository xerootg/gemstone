package io.github.xerootg.gemstone.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException

class LanRoutingTest {
    private val network = FakeNetwork()
    private val home = InetAddress.getByAddress("nas", byteArrayOf(192.toByte(), 168.toByte(), 1, 20))
    private val public = InetAddress.getByAddress("example", byteArrayOf(93, 184.toByte(), 216.toByte(), 34))

    // A system resolver that knows only the public name.
    private val system = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = if (hostname == "example.com") listOf(public) else throw UnknownHostException(hostname)
    }

    @Test
    fun aSocketToAHomeAddressGoesThroughTheLocalNetworkWhileTheDefaultIsElsewhere() {
        val lan = FakeLan()
        network.lan = lan
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse())
        // The test server is on this machine; count it as at home, as a private address would be.
        val factory = LanSocketFactory(network, LanNames(network, system = system)) { true }
        factory.createSocket().use { it.connect(InetSocketAddress(server.hostName, server.port), 1000) }
        assertEquals(1, lan.bound.size)
        server.shutdown()
    }

    @Test
    fun withoutALocalRouteOrToAPublicAddressSocketsGoTheDefaultWay() {
        val server = MockWebServer().apply { start() }
        val names = LanNames(network, system = system)
        // No local route: nothing is bound.
        LanSocketFactory(network, names) { true }.createSocket().use { it.connect(InetSocketAddress(server.hostName, server.port), 1000) }
        val lan = FakeLan()
        network.lan = lan
        // A local route, but an address that is not only at home.
        LanSocketFactory(network, names) { false }.createSocket().use { it.connect(InetSocketAddress(server.hostName, server.port), 1000) }
        assertTrue(lan.bound.isEmpty())
        server.shutdown()
    }

    @Test
    fun aNameTheDefaultRouteDoesNotKnowIsAskedOfTheLocalNetworkAndRemembered() {
        val lan = FakeLan(mapOf("nas.example.net" to listOf(home)))
        network.lan = lan
        val names = LanNames(network, system = system)
        assertEquals(listOf(home), names.lookup("nas.example.net"))
        assertTrue(names.fromLan(home))
        // A public name the default route knows never troubles the local network.
        assertEquals(listOf(public), names.lookup("example.com"))
        assertEquals(listOf("nas.example.net"), lan.asked)
        assertFalse(names.fromLan(public))
    }

    @Test
    fun theOwnersServersAndHomeOnlyNamesAreAskedAtHomeFirst() {
        val lan = FakeLan(mapOf("music.example.com" to listOf(home), "nas.local" to listOf(home)))
        network.lan = lan
        val names = LanNames(network, home = { setOf("music.example.com") }, system = system)
        assertEquals(listOf(home), names.lookup("music.example.com"))
        assertEquals(listOf(home), names.lookup("nas.local"))
        assertEquals(listOf("music.example.com", "nas.local"), lan.asked)
    }

    @Test
    fun withoutALocalRouteNamesAreLookedUpAsUsual() {
        val names = LanNames(network, home = { setOf("example.com") }, system = system)
        assertEquals(listOf(public), names.lookup("example.com"))
    }

    @Test
    fun onlyPrivateLinkLocalAndUniqueLocalAddressesCountAsHome() {
        assertTrue(onlyLocal(home))
        assertTrue(onlyLocal(InetAddress.getByName("10.0.0.5")))
        assertTrue(onlyLocal(InetAddress.getByName("169.254.10.1")))
        assertTrue(onlyLocal(InetAddress.getByName("fd12:3456::1")))
        assertFalse(onlyLocal(public))
        assertFalse(onlyLocal(InetAddress.getByName("127.0.0.1")))
        assertFalse(onlyLocal(InetAddress.getByName("100.64.0.1")))
    }

    @Test
    fun backOnANetworkOrReachingFurtherRunsTheActionButShrinkingDoesNot() = runTest(UnconfinedTestDispatcher()) {
        val reach = MutableStateFlow(Reach.Internet)
        val state = object : NetworkState {
            override val reach = reach
            override val lan: LanRoute? = null
        }
        var ran = 0
        val watching = CoroutineScope(coroutineContext + Job())
        state.whenBack(watching) { ran++ }
        reach.value = Reach.None
        assertEquals(0, ran)
        reach.value = Reach.Local
        assertEquals(1, ran)
        reach.value = Reach.Internet
        assertEquals(2, ran)
        reach.value = Reach.Local
        assertEquals(2, ran)
        watching.coroutineContext[Job]!!.cancel()
    }
}
