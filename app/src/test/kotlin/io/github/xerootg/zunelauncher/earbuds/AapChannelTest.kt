package io.github.xerootg.zunelauncher.earbuds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.lang.reflect.InvocationTargetException

class AapChannelTest {
    private val logged = mutableListOf<String>()
    private var hiddenCalls = 0

    private fun hidden(result: () -> String): () -> String = {
        hiddenCalls++
        result()
    }

    @Test
    fun aRefusedPublicRouteFallsBackToTheHiddenOne() {
        val socket = openSocket({ throw IllegalArgumentException("invalid psm") }, hidden { "hidden" }, logged::add)
        assertEquals("hidden", socket)
        assertEquals(1, hiddenCalls)
        assertEquals(
            listOf("public route refused: IllegalArgumentException: invalid psm", "opened by hidden route"),
            logged,
        )
    }

    @Test
    fun aWorkingPublicRouteLeavesTheHiddenOneUntouched() {
        assertEquals("public", openSocket({ "public" }, hidden { "hidden" }, logged::add))
        assertEquals(0, hiddenCalls)
        assertEquals(listOf("opened by public route"), logged)
    }

    @Test
    fun withBothRoutesFailingThereIsNoChannelAndBothReasonsAreLogged() {
        val socket = openSocket<String>(
            { throw IllegalArgumentException("invalid psm") },
            hidden { throw InvocationTargetException(IOException("socket refused")) },
            logged::add,
        )
        assertNull(socket)
        assertEquals(
            listOf(
                "public route refused: IllegalArgumentException: invalid psm",
                "hidden route failed: IOException: socket refused",
            ),
            logged,
        )
    }

    @Test
    fun withoutThePublicRouteTheHiddenOneIsTried() {
        assertEquals("hidden", openSocket(null, hidden { "hidden" }, logged::add))
        assertNull(openSocket<String>(null, { throw NoSuchMethodException("gone") }, logged::add))
        assertEquals(listOf("opened by hidden route", "hidden route failed: NoSuchMethodException: gone"), logged)
    }

    @Test
    fun aRefusedPermissionEndsItWithoutTheHiddenRoute() {
        assertNull(openSocket({ throw SecurityException("no permission") }, hidden { "hidden" }, logged::add))
        assertEquals(0, hiddenCalls)
    }

    @Test
    fun aPublicSocketThatFailsToOpenFallsBackToo() {
        assertEquals("hidden", openSocket({ throw IOException("busy") }, hidden { "hidden" }, logged::add))
    }

    @Test
    fun anyOtherPublicRouteFailureFallsBackInsteadOfCrashing() {
        val socket = openSocket({ throw UnsupportedOperationException("no") }, hidden { "hidden" }, logged::add)
        assertEquals("hidden", socket)
        assertEquals(
            listOf("public route failed: UnsupportedOperationException: no", "opened by hidden route"),
            logged,
        )
    }
}
