package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.homeassistant.HaDomain
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.homeassistant.haActionId
import io.github.xerootg.gemstone.automation.webhooks.WebHook
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.automation.webhooks.webHookActionId
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
        automation = Automation(accounts, values, FakeBox(), ActionHttp(OkHttpClient()), noOpeners()) { matches ->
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

    // Waits for the saved server's status to be [status]; the timeout only stops a hang.
    private fun waitForStatus(status: Automation.HaStatus) = runBlocking {
        withTimeout(60_000) { automation.homeAssistantStatus.first { it == status } }
    }

    @Test
    fun aTokenThatCannotBeOpenedIsToldApartFromAServerStillBeingMade() {
        signIn("ha-1", "http://home.example/")
        // The sealed token no longer opens, as after the key store was lost.
        values.map["secret:ha-1"] = "cannot be opened"
        start()
        waitForStatus(Automation.HaStatus.FAILED)
        assertNull(automation.homeAssistant.value)
        assertFalse(automation.signedOutWithChoices())
    }

    @Test
    fun aSavedAddressThatNoLongerReadsIsToldApartFromAToken() {
        signIn("ha-1", "not an address")
        start()
        waitForStatus(Automation.HaStatus.BAD_ADDRESS)
        assertNull(automation.homeAssistant.value)
    }

    @Test
    fun aChoiceReadOnceStillFollowsLaterChangesAndForgetting() {
        val server = "http://home.example/"
        values.map[ChoiceStore.key(server, HaDomain.SCENE)] = """[{"id":"scene.evening","name":"Evening"}]"""
        start()
        val choices = automation.choices
        assertEquals(listOf("scene.evening"), choices.chosen(server, HaDomain.SCENE)?.map { it.id })
        choices.toggle(server, HaDomain.SCENE, Chosen("scene.morning", "Morning"), on = true)
        assertEquals(listOf("scene.evening", "scene.morning"), choices.chosen(server, HaDomain.SCENE)?.map { it.id })
        choices.forget(server, listOf(HaDomain.SCENE))
        assertNull(choices.chosen(server, HaDomain.SCENE))
    }

    @Test
    fun signedOutWithChoicesKeptIsToldApartFromNothingChosen() {
        signIn("ha-1", "http://home.example/")
        start()
        waitForStatus(Automation.HaStatus.READY)
        assertFalse(automation.signedOutWithChoices())
        automation.choices.toggle("http://home.example/", HaDomain.LOCK, Chosen("lock.front_door", "Front door"), on = true)
        accounts.remove("ha-1")
        waitForStatus(Automation.HaStatus.NONE)
        assertTrue(automation.signedOutWithChoices())
    }

    @Test
    fun webHooksAddedAndEditedFromSettingsAreStoredSealedAsBefore() = runBlocking {
        start()
        val hook = WebHook("", "gate", "https://example.org/open?key=secret", WebHook.POST, body = "{\"a\":1}", headers = "X-Key: secret", guarded = true)
        assertTrue(automation.save(hook, adding = true))
        assertTrue(automation.save(hook.copy(name = "lights", guarded = false), adding = true))
        val kept = automation.hooks.hooks.value!!
        assertEquals(listOf("gate", "lights"), kept.map { it.name })
        assertTrue(kept[0].guarded)
        assertTrue(automation.save(kept[0].copy(name = "front gate"), adding = false))
        // Edited in place, the order stays the owner's.
        assertEquals(listOf("front gate", "lights"), automation.hooks.hooks.value!!.map { it.name })
        // Only the sealed text is written: nothing of the address, headers or body in plain.
        val stored = values.map[WebHookStore.KEY]!!
        assertTrue(stored.startsWith("sealed:"))
        assertFalse(values.map.values.any { "secret" in it || "example.org" in it })
        // A fresh store opening the same text reads the same hooks, as after a restart.
        val again = WebHookStore(values, FakeBox()).apply { load() }
        assertEquals(automation.hooks.hooks.value, again.hooks.value)
    }

    @Test
    fun removingAHookFromSettingsTakesNoOtherPinOff() {
        start()
        runBlocking { assertTrue(automation.save(WebHook("", "gate", "https://example.org/x"), adding = true)) }
        val id = automation.hooks.hooks.value!!.single().id
        val before = dropped.size
        automation.remove(id)
        runBlocking {
            withTimeout(60_000) { automation.hooks.hooks.first { it?.isEmpty() == true } }
            // Pins are dropped for that hook alone: none of the other pins match.
            withTimeout(60_000) { while (dropped.size == before) delay(10) }
        }
        assertEquals(listOf(emptyList<String>() to false), dropped.drop(before))
    }

    @Test
    fun aHomeAddressIsAddedWithoutTypingTheTokenAgain() {
        // A local mock server answers as Home Assistant to the saved token only.
        val home = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) = when {
                    request.getHeader("Authorization") != "Bearer token" -> MockResponse().setResponseCode(401)
                    request.path == "/api/" -> MockResponse().setBody("""{"message":"API running."}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
            start()
        }
        try {
            signIn("ha-1", "http://outside.invalid/")
            start()
            val homeUrl = home.url("/").toString()
            assertNull(runBlocking { automation.signIn("ha-1", "http://outside.invalid/", "", homeUrl) })
            assertEquals(homeUrl, accounts.accounts.value.single().homeAddress)
            assertEquals("token", accounts.secret("ha-1"))
            assertTrue(home.requestCount > 0)
        } finally {
            home.shutdown()
        }
    }
}
