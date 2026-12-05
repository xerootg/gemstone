package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.automation.homeassistant.HaDomain
import io.github.xerootg.zunelauncher.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.zunelauncher.automation.homeassistant.haActionId
import io.github.xerootg.zunelauncher.automation.webhooks.webHookActionId
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.AccountStore
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class AutomationTest {
    private class MapValues : KeyValues {
        val map: MutableMap<String, String> = Collections.synchronizedMap(HashMap())
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private class FakeBox : SecretBox {
        override fun seal(plain: String) = "sealed:" + plain.reversed()
        override fun open(sealed: String) = sealed.removePrefix("sealed:").takeIf { it != sealed }?.reversed()
    }

    private val values = MapValues()
    private val accounts = AccountStore(values, FakeBox())

    // Each call to drop pins: what its matcher took of a few pins, and whether a server was
    // published while it ran.
    private val dropped: MutableList<Pair<List<String>, Boolean>> = Collections.synchronizedList(ArrayList())
    private lateinit var automation: Automation

    // The first build starts inside the constructor, so it can ask to drop pins before the
    // constructor has returned; the matcher waits here for the finished object instead of
    // reading a field that may not be set yet.
    private val made = CompletableDeferred<Automation>()

    private val pins = listOf(haActionId("scene.evening"), haActionId("lock.front_door"), webHookActionId("abc"))

    private fun start() {
        automation = Automation(accounts, values, FakeBox(), ActionHttp(OkHttpClient())) { matches ->
            dropped += pins.filter(matches) to (made.await().homeAssistant.value != null)
        }
        made.complete(automation)
    }

    private fun signIn(id: String, address: String) = accounts.save(Account(id, Account.HOME_ASSISTANT, address, "", "home"), "token")

    // Waits for the published server to satisfy [what]; the timeout only stops a hang.
    private fun waitFor(what: (HomeAssistantActions?) -> Boolean) = runBlocking {
        withTimeout(60_000) { automation.homeAssistant.first(what) }
    }

    @Test
    fun signingBackInToTheSameServerKeepsTheChoiceAndThePins() {
        signIn("ha-1", "http://home.example/")
        start()
        waitFor { it?.accountId == "ha-1" }
        val server = automation.homeAssistant.value!!.server
        automation.choices.toggle(server, HaDomain.SCENE, Chosen("scene.evening", "Evening"), on = true)

        accounts.remove("ha-1")
        waitFor { it == null }
        signIn("ha-2", "http://home.example/")
        waitFor { it?.accountId == "ha-2" }

        assertEquals(listOf(Chosen("scene.evening", "Evening")), automation.choices.chosen(automation.homeAssistant.value!!.server, HaDomain.SCENE))
        // Only the first sign-in, with no server on record, cleared pins of unknown origin.
        assertEquals(1, dropped.size)
    }

    @Test
    fun aDifferentServerDropsTheOldPinsAndChoiceBeforeItIsPublished() {
        signIn("ha-1", "http://home.example/")
        start()
        waitFor { it?.accountId == "ha-1" }
        automation.choices.toggle("http://home.example/", HaDomain.SCENE, Chosen("scene.evening", "Evening"), on = true)

        accounts.remove("ha-1")
        waitFor { it == null }
        signIn("ha-2", "http://cabin.example/")
        waitFor { it?.accountId == "ha-2" }

        // Only Home Assistant pins go, and no server was there to fire one while they went.
        val haPins = listOf(haActionId("scene.evening"), haActionId("lock.front_door"))
        assertEquals(listOf(haPins to false, haPins to false), dropped.toList())
        assertNull(automation.choices.chosen("http://home.example/", HaDomain.SCENE))
        assertFalse(values.map.keys.any { it.startsWith(ChoiceStore.key("http://home.example/", "")) })
    }
}
