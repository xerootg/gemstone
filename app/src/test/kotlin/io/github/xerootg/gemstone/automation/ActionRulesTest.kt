package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.automation.homeassistant.HaClient
import io.github.xerootg.gemstone.automation.homeassistant.HaEntity
import io.github.xerootg.gemstone.automation.homeassistant.HaSource
import io.github.xerootg.gemstone.automation.homeassistant.HaVerb
import io.github.xerootg.gemstone.automation.homeassistant.HomeAssistantActions
import io.github.xerootg.gemstone.automation.homeassistant.lockAction
import io.github.xerootg.gemstone.automation.webhooks.WebHook
import io.github.xerootg.gemstone.automation.webhooks.WebHookActions
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.SecretBox
import io.github.xerootg.gemstone.ui.HOLD_MILLIS
import io.github.xerootg.gemstone.ui.holdComplete
import io.github.xerootg.gemstone.ui.holdFill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionRulesTest {
    private class MapValues : KeyValues {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** Stands in for the key store; opens only what it sealed. */
    private object PlainBox : SecretBox {
        override fun seal(plain: String) = "sealed:$plain"
        override fun open(sealed: String) = sealed.removePrefix("sealed:").takeIf { it != sealed }
    }

    private val scene = AutomationAction("ha:scene.evening", "evening", "scene", Risk.Plain, HaVerb.ACTIVATE)
    private val guarded = AutomationAction("hook:1", "garage", "web hook", Risk.Guarded, "send")

    private fun lock(state: String, code: Boolean = false) = HaEntity(
        "lock.front_door",
        state,
        JsonObject(mapOf("friendly_name" to JsonPrimitive("Front door")) + if (code) mapOf("code_format" to JsonPrimitive("^\\d{4}$")) else emptyMap()),
    )

    @Test
    fun aPlainActionFiresOnATap() {
        val tapped = tap(scene) as Tap.Fire
        assertSame(scene, tapped.request.action)
        assertNull(tapped.request.code)
    }

    @Test
    fun aGuardedActionNeverFiresOnATap() {
        assertTrue(tap(guarded) is Confirmation)
    }

    @Test
    fun aBlockedActionDoesNothingAndSaysWhy() {
        val wait = tap(scene.copy(blocked = "busy")) as Tap.Wait
        assertEquals("busy", wait.line)
        assertTrue(tap(guarded.copy(blocked = "busy")) is Tap.Wait)
    }

    @Test
    fun aHoldSendsTheCodeOnlyWhereOneIsAskedFor() {
        val confirm = tap(guarded) as Confirmation
        assertNull(afterHold(confirm, "1234").code)
        val locked = tap(lockAction(lock("locked", code = true))) as Confirmation
        assertEquals("1234", afterHold(locked, "1234").code)
    }

    @Test
    fun anActionThatNeedsACodeAlwaysOpensTheConfirmation() {
        // Plain, but the code can only be typed into the confirmation.
        val plainWithCode = scene.copy(needsCode = true)
        val confirm = tap(plainWithCode) as Confirmation
        assertEquals("1234", afterHold(confirm, "1234").code)
        // Locking a lock that wants a code: plain, yet it asks for the code each time.
        val unlocked = lockAction(lock("unlocked", code = true))
        assertEquals(Risk.Plain, unlocked.risk)
        assertEquals(HaVerb.LOCK, unlocked.verb)
        assertTrue(tap(unlocked) is Confirmation)
    }

    @Test
    fun aLockStateIsMarkedLastKnownOnceItsReadIsOld() {
        assertNull(HomeAssistantActions.lastKnown(null, readAt = 1_000, now = 1_000 + HomeAssistantActions.FRESH_MILLIS))
        assertEquals("last known just now", HomeAssistantActions.lastKnown(null, readAt = 1_000, now = 1_001 + HomeAssistantActions.FRESH_MILLIS))
        assertEquals("not read yet", HomeAssistantActions.lastKnown(null, readAt = null, now = 0))
        // A failed read marks even a fresh one.
        assertEquals("last known just now", HomeAssistantActions.lastKnown("cannot be reached", readAt = 1_000, now = 1_000))
        assertEquals("last known 5 min ago", HomeAssistantActions.lastKnown(null, readAt = 0, now = 5 * 60_000 + 1))
        assertEquals("last known 3 h ago", HomeAssistantActions.lastKnown(null, readAt = 0, now = 3 * 3_600_000L))
        assertEquals("last known 4 days ago", HomeAssistantActions.lastKnown(null, readAt = 0, now = 4 * 86_400_000L))
    }

    @Test
    fun aLockLastKnownShowsItsStateAndCanStillBeUsed() {
        // The action reads the lock before it is sent, so acting on the state last read is safe.
        val locked = lockAction(lock("locked"), lastKnown = "last known 5 min ago")
        assertEquals("locked · last known 5 min ago", locked.state)
        assertTrue(tap(locked) is Confirmation)
        assertEquals(HaVerb.UNLOCK, locked.verb)
        val unlocked = lockAction(lock("unlocked"), lastKnown = "last known 5 min ago")
        assertTrue(tap(unlocked) is Tap.Fire)
        // Last seen moving, or not known: locking is offered, the safe way.
        for (state in listOf("unlocking", "unavailable", "weird")) {
            val action = lockAction(lock(state), lastKnown = "last known 1 h ago")
            assertNull(action.blocked)
            assertEquals(HaVerb.LOCK, action.verb)
        }
        // An action under way still waits for it, read or not.
        assertTrue(tap(lockAction(lock("locked"), pending = "unlocking", lastKnown = "last known just now")) is Tap.Wait)
    }

    @Test
    fun aLockInEachState() {
        // Locked: a tap only opens the confirmation to unlock.
        val locked = lockAction(lock("locked"))
        assertEquals(Risk.Guarded, locked.risk)
        assertEquals(HaVerb.UNLOCK, locked.verb)
        assertTrue(tap(locked) is Confirmation)
        // Unlocked, open or jammed: a tap locks it.
        for (state in listOf("unlocked", "open", "jammed")) {
            val action = lockAction(lock(state))
            assertEquals(state, action.state)
            assertEquals(HaVerb.LOCK, action.verb)
            assertTrue(state, tap(action) is Tap.Fire)
        }
        // Moving, unavailable or unknown: a tap does nothing.
        for (state in listOf("locking", "unlocking", "opening", "unavailable", "unknown", "")) {
            assertTrue(state, tap(lockAction(lock(state))) is Tap.Wait)
        }
        assertEquals("state unknown", lockAction(lock("unknown")).state)
        // While an action is under way the pending state rules.
        assertTrue(tap(lockAction(lock("locked"), pending = "unlocking")) is Tap.Wait)
    }

    private companion object {
        const val SERVER = "http://home.example/"
    }

    private val signedOut = MutableStateFlow<HomeAssistantActions?>(null)

    private fun sources(
        hooks: List<WebHook>?,
        ha: StateFlow<HomeAssistantActions?> = signedOut,
        choices: ChoiceStore = ChoiceStore(MapValues()),
    ): List<ActionSource> {
        var ids = 0
        val store = WebHookStore(MapValues(), PlainBox) { (++ids).toString() }
        if (hooks != null) {
            store.load()
            hooks.forEach { store.add(it) }
        }
        return listOf(HaSource(ha, choices), WebHookActions(store, OkHttpClient(), ActionTime.System))
    }

    private fun signedIn(): StateFlow<HomeAssistantActions?> =
        MutableStateFlow(HomeAssistantActions("ha-1", "http://home.example/", HaClient(OkHttpClient(), OkHttpClient(), "http://127.0.0.1:9/".toHttpUrl(), "t", ActionTime.System)))

    @Test
    fun aPinNeverFiresAGuardedAction() {
        assertTrue(pinTap(scene) is PinTap.Fire)
        assertSame(PinTap.OpenPage, pinTap(guarded))
        assertSame(PinTap.OpenPage, pinTap(null))
        assertSame(PinTap.OpenPage, pinTap(scene.copy(blocked = "busy")))
        assertSame(PinTap.OpenPage, pinTap(scene.copy(needsCode = true)))
        // An unlocked lock's tap would lock it, a plain action, yet its pin still only opens the page.
        val pinnedLock = pinned(Pin.Action("ha:lock.front_door", "front door"), sources(emptyList(), signedIn()))
        assertTrue(pinnedLock is Pinned.Opens)
        // A guarded web hook pinned to home only opens the page.
        val gate = pinned(Pin.Action("hook:1", "gate"), sources(listOf(WebHook("", "gate", "https://example.org/y", guarded = true)))) as Pinned.Known
        assertSame(PinTap.OpenPage, pinTap(gate.action))
    }

    @Test
    fun whatAPinStandsFor() {
        val all = sources(listOf(WebHook("", "lights", "https://example.org/x")))
        val plain = pinned(Pin.Action("hook:1", "old name"), all) as Pinned.Known
        assertEquals("lights", plain.action.name)
        assertTrue(pinTap(plain.action) is PinTap.Fire)
        assertSame(Pinned.Gone, pinned(Pin.Action("hook:3", "x"), all))
        // Before the hooks are read, a pin is not known, and not gone either.
        assertTrue(pinned(Pin.Action("hook:1", "x"), sources(null)) is Pinned.Opens)
        assertTrue(pinned(Pin.Action("ha:scene.evening", "evening"), all) is Pinned.Unavailable)
        val scenePin = pinned(Pin.Action("ha:scene.evening", "evening"), sources(emptyList(), signedIn())) as Pinned.Known
        assertTrue(pinTap(scenePin.action) is PinTap.Fire)
        // A kind this version does not know is kept, but cannot be used.
        assertEquals(Pinned.Unavailable("x", UNKNOWN_KIND), pinned(Pin.Action("cmd:1", "x"), all))
    }

    @Test
    fun aPinIsKeptWhileTheHookListCannotBeRead() {
        val values = MapValues().apply { put(WebHookStore.KEY, "cannot be opened") }
        val store = WebHookStore(values, PlainBox).apply { load() }
        val what = pinned(Pin.Action("hook:1", "lights"), listOf(WebHookActions(store, OkHttpClient(), ActionTime.System)))
        assertEquals(Pinned.Unavailable("lights", WebHookStore.UNREADABLE), what)
    }

    @Test
    fun thePageShowsOnlyKindsWithSomethingChosen() {
        // Signed out, no hooks: nothing to use, so the page holds only the row to settings.
        assertEquals(emptyList<Section>(), pageSections(sources(emptyList()), null))
        // Signed in but nothing chosen yet: still nothing.
        val choices = ChoiceStore(MapValues())
        assertEquals(emptyList<Section>(), pageSections(sources(emptyList(), signedIn(), choices), null))
        // A choice the owner made and then emptied again shows nothing either.
        choices.toggle(SERVER, "scene", Chosen("scene.evening", "Evening"), on = true)
        choices.toggle(SERVER, "scene", Chosen("scene.evening", "Evening"), on = false)
        assertEquals(emptyList<Section>(), pageSections(sources(emptyList(), signedIn(), choices), null))
    }

    @Test
    fun whileTheHooksAreBeingOpenedThePageWaitsOnThemRatherThanSayingNone() {
        assertEquals(listOf("web hooks"), pageSections(sources(null), null).map { it.title })
    }

    @Test
    fun anEmptyPageSaysWhyItIsEmpty() {
        // Unreadable hooks show no section, and the page says so instead of claiming none was chosen.
        val values = MapValues().apply { put(WebHookStore.KEY, "cannot be opened") }
        val store = WebHookStore(values, PlainBox).apply { load() }
        assertEquals(emptyList<Section>(), pageSections(listOf(WebHookActions(store, OkHttpClient(), ActionTime.System)), null))
        assertEquals("the saved web hooks could not be read: tap for what to do in settings", nothingShownLine("web hooks".takeIf { store.unreadable.value }, haFailed = false, haSignedOutWithChoices = false))
        assertEquals("home assistant cannot be used right now: tap to see why in settings", nothingShownLine(null, haFailed = true, haSignedOutWithChoices = false))
        assertEquals("home assistant is signed out: tap to sign in again in settings", nothingShownLine(null, haFailed = false, haSignedOutWithChoices = true))
        assertEquals("nothing is chosen yet: tap to set up automation in settings", nothingShownLine(null, haFailed = false, haSignedOutWithChoices = false))
    }

    @Test
    fun theSectionsComeFromWhatIsChosen() {
        val choices = ChoiceStore(MapValues())
        choices.toggle(SERVER, "scene", Chosen("scene.evening", "Evening"), on = true)
        val hooks = listOf(WebHook("", "lights", "https://example.org/x"))
        val scenesOnly = sources(hooks, signedIn(), choices)
        assertEquals(listOf("scenes", "web hooks"), pageSections(scenesOnly, null).map { it.title })
        choices.toggle(SERVER, "lock", Chosen("lock.front_door", "Front door"), on = true)
        val inside = sources(hooks, signedIn(), choices)
        val sections = pageSections(inside, null)
        assertEquals(listOf("scenes", "locks", "web hooks"), sections.map { it.title })
        assertEquals(1, sectionIndex("ha:lock.front_door", sections, inside))
        assertEquals(2, sectionIndex("hook:1", sections, inside))
        assertEquals(0, sectionIndex("cmd:1", sections, inside))
        // Signed out, the chosen scenes and locks cannot be used, so only the hooks are left.
        assertEquals(listOf("web hooks"), pageSections(sources(hooks, signedOut, choices), null).map { it.title })
    }

    @Test
    fun aPinnedLockNotOnTheListStillOpensItsSection() {
        val choices = ChoiceStore(MapValues())
        choices.toggle(SERVER, "scene", Chosen("scene.evening", "Evening"), on = true)
        val inside = sources(emptyList(), signedIn(), choices)
        val sections = pageSections(inside, "ha:lock.back_door")
        assertEquals(listOf("scenes", "locks"), sections.map { it.title })
        assertEquals(1, sectionIndex("ha:lock.back_door", sections, inside))
        // Only that page visit: opened plainly, the locks section is not there.
        assertEquals(listOf("scenes"), pageSections(inside, null).map { it.title })
    }

    @Test
    fun theChoiceKeepsTheOwnersOrderAndIsStoredAsBefore() {
        val values = MapValues()
        val choices = ChoiceStore(values)
        assertNull(choices.chosen(SERVER, "scene"))
        choices.toggle(SERVER, "scene", Chosen("scene.evening", "Evening"), on = true)
        choices.toggle(SERVER, "scene", Chosen("scene.morning", "Morning"), on = true)
        choices.toggle(SERVER, "scene", Chosen("scene.away", "Away"), on = true)
        choices.move(SERVER, "scene", "scene.away", -2)
        assertEquals(listOf("scene.away", "scene.evening", "scene.morning"), choices.chosen(SERVER, "scene")!!.map { it.id })
        // The stored form the page and the picker have always read: one list per server and kind.
        assertEquals(
            """[{"id":"scene.away","name":"Away"},{"id":"scene.evening","name":"Evening"},{"id":"scene.morning","name":"Morning"}]""",
            values.map["chosen:$SERVER:scene"],
        )
        // Read back by a fresh store, as after a restart, it is the same list in the same order.
        assertEquals(choices.chosen(SERVER, "scene"), ChoiceStore(values).chosen(SERVER, "scene"))
    }

    @Test
    fun aHoldIsTimedOnTheClock() {
        assertEquals(0f, holdFill(0), 0f)
        assertEquals(0.5f, holdFill(HOLD_MILLIS / 2), 0.001f)
        assertEquals(1f, holdFill(HOLD_MILLIS * 3), 0f)
        assertFalse(holdComplete(0))
        assertFalse(holdComplete(HOLD_MILLIS - 1))
        assertTrue(holdComplete(HOLD_MILLIS))
        // About a second: never shortened to a tap.
        assertTrue(HOLD_MILLIS in 900L..1200L)
    }

    @Test
    fun actionPinsKeepTheirIdThroughARename() {
        val pin = Pin.Action("hook:1", "a | name")
        assertEquals(pin, Pin.decode(pin.encoded))
        assertEquals(Pin.Action("hook:1", "other").identity, pin.identity)
    }
}
