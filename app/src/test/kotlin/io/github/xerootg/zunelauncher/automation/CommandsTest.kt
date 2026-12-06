package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.apps.ShortcutState
import io.github.xerootg.zunelauncher.automation.commands.Command
import io.github.xerootg.zunelauncher.automation.commands.CommandActions
import io.github.xerootg.zunelauncher.automation.commands.CommandForm
import io.github.xerootg.zunelauncher.automation.commands.LinkCommand
import io.github.xerootg.zunelauncher.automation.commands.Look
import io.github.xerootg.zunelauncher.automation.commands.Opener
import io.github.xerootg.zunelauncher.automation.commands.ShortcutCommand
import io.github.xerootg.zunelauncher.automation.commands.Tasker
import io.github.xerootg.zunelauncher.automation.commands.TaskerStatus
import io.github.xerootg.zunelauncher.automation.commands.TaskerTask
import io.github.xerootg.zunelauncher.automation.commands.linkProblem
import io.github.xerootg.zunelauncher.automation.commands.openedAddress
import io.github.xerootg.zunelauncher.automation.commands.ShortcutAccess
import io.github.xerootg.zunelauncher.automation.commands.ShortcutOpener
import io.github.xerootg.zunelauncher.automation.commands.shortcutLine
import io.github.xerootg.zunelauncher.automation.commands.shownLink
import io.github.xerootg.zunelauncher.automation.commands.taskerCall
import io.github.xerootg.zunelauncher.automation.commands.taskerCheck
import io.github.xerootg.zunelauncher.automation.commands.taskerLine
import io.github.xerootg.zunelauncher.automation.commands.taskerStatus
import io.github.xerootg.zunelauncher.automation.webhooks.WebHookStore
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CommandsTest {
    private class MapValues : KeyValues {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** Stands in for the key store: reversible, and visibly not the plain text. */
    private class FakeBox : SecretBox {
        override fun seal(plain: String) = "sealed:" + java.util.Base64.getEncoder().encodeToString(plain.reversed().toByteArray())
        override fun open(sealed: String) = sealed.removePrefix("sealed:").takeIf { it != sealed }?.let { String(java.util.Base64.getDecoder().decode(it)).reversed() }
    }

    private val values = MapValues()
    private var ids = 0

    private fun tasks(opener: Opener<TaskerTask>) = CommandActions(
        "tasker", "tasker task", "tasker", "run",
        SealedList(values, FakeBox(), "commands:tasker", TaskerTask.serializer(), TaskerTask::id, { it, id -> it.copy(id = id) }) { (++ids).toString() },
        opener,
    ) { "tasker task" }

    private fun shortcuts(opener: FakeOpener<ShortcutCommand>) = CommandActions(
        "shortcut", "app shortcut", "app shortcuts", "open",
        SealedList(values, FakeBox(), "commands:shortcuts", ShortcutCommand.serializer(), ShortcutCommand::id, { it, id -> it.copy(id = id) }) { (++ids).toString() },
        opener,
    ) { it.appName }

    private fun links(opener: FakeOpener<LinkCommand>, store: MapValues = values) = CommandActions(
        "link", "link", "links", "open",
        SealedList(store, FakeBox(), "commands:links", LinkCommand.serializer(), LinkCommand::id, { it, id -> it.copy(id = id) }) { (++ids).toString() },
        opener,
    ) { shownLink(it.address) }

    private fun <T : Command> CommandActions<T>.added(command: T): AutomationAction {
        val kept = store.add(command)
        refresh()
        return action(kept)
    }

    // What a tap, and a completed hold where one is asked for, send.
    private fun requestFor(action: AutomationAction): FireRequest = when (val decided = tap(action)) {
        is Tap.Fire -> decided.request
        is Confirmation -> afterHold(decided, null)
        is Tap.Wait -> error("blocked: ${decided.line}")
    }

    @Test
    fun taskersBroadcastNamesTheTaskExactly() {
        val odd = "Lights / Off: 100% \"now\" ünïcode %par1 & <x>\nsecond line"
        val call = taskerCall("net.dinglisch.android.taskerm", odd, 42)
        assertEquals("net.dinglisch.android.taskerm", call.packageName)
        assertEquals("net.dinglisch.android.tasker.ACTION_TASK", call.action)
        assertEquals("id:42", call.data)
        assertEquals(mapOf("version_number" to "1.1", "task_name" to odd), call.extras)
        // Each call distinct, so two are never taken for one.
        assertFalse(taskerCall("p", odd, 1).data == taskerCall("p", odd, 2).data)
        assertEquals("net.dinglisch.android.tasker.PERMISSION_RUN_TASKS", Tasker.PERMISSION)
    }

    @Test
    fun theCheckForTaskersReceiverLooksLikeTheBroadcastItStandsFor() {
        val check = taskerCheck("net.dinglisch.android.taskerm", 7)
        val send = taskerCall("net.dinglisch.android.taskerm", "evening", 8)
        // Tasker's receiver matches only a broadcast with its kind of data, so the check carries it too.
        assertTrue(check.data.startsWith("id:"))
        assertEquals(send.data.substringBefore(':'), check.data.substringBefore(':'))
        assertEquals(send.action, check.action)
        assertEquals(send.packageName, check.packageName)
    }

    @Test
    fun withNoneSavedThePhoneIsAskedNothingExceptForSettings() {
        val opener = FakeOpener<TaskerTask>(Look(all = taskerLine(TaskerStatus.NoAccess)))
        val kind = tasks(opener)
        kind.refresh()
        assertEquals(0, opener.looked.get())
        assertEquals(Look(), kind.look.value)
        kind.refresh(always = true)
        assertEquals(1, opener.looked.get())
        assertEquals(taskerLine(TaskerStatus.NoAccess), kind.look.value?.all)
    }

    @Test
    fun aRowIsGreyedByTheLookItIsGiven() {
        val kind = tasks(FakeOpener())
        val kept = kind.store.add(TaskerTask("", "evening"))
        kind.refresh()
        assertNull(kind.action(kept).blocked)
        val line = taskerLine(TaskerStatus.NoAccess)
        assertEquals(line, kind.action(kept, Look(all = line)).blocked)
        assertNull(kind.action(kept, null).blocked)
    }

    @Test
    fun taskersStateNamesTheFirstThingToSwitchOn() {
        assertEquals(TaskerStatus.NotInstalled, taskerStatus(null, permission = true, enabled = true, access = true, receiver = true))
        assertEquals(TaskerStatus.NoPermission, taskerStatus("t", permission = false, enabled = null, access = null, receiver = false))
        assertEquals(TaskerStatus.Off, taskerStatus("t", permission = true, enabled = false, access = true, receiver = true))
        assertEquals(TaskerStatus.NoAccess, taskerStatus("t", permission = true, enabled = true, access = false, receiver = true))
        // Preferences that cannot be read count as not set.
        assertEquals(TaskerStatus.NoAccess, taskerStatus("t", permission = true, enabled = true, access = null, receiver = true))
        assertEquals(TaskerStatus.NoReceiver, taskerStatus("t", permission = true, enabled = true, access = true, receiver = false))
        assertEquals(TaskerStatus.Ready, taskerStatus("t", permission = true, enabled = true, access = true, receiver = true))
        assertEquals("tasker is not installed on this phone", taskerLine(TaskerStatus.NotInstalled))
        assertEquals("in tasker, switch on preferences, misc, allow external access", taskerLine(TaskerStatus.NoAccess))
        assertNull(taskerLine(TaskerStatus.Ready))
    }

    @Test
    fun aTaskerThatCannotTakeTasksGreysEveryTaskAndSendsNothing() {
        for (status in listOf(TaskerStatus.NotInstalled, TaskerStatus.NoPermission, TaskerStatus.NoAccess)) {
            val opener = FakeOpener<TaskerTask>(Look(all = taskerLine(status)))
            val kind = tasks(opener)
            val action = kind.added(TaskerTask("", "evening"))
            assertEquals(taskerLine(status), action.blocked)
            assertEquals(taskerLine(status), (tap(action) as Tap.Wait).line)
            assertSame(PinTap.OpenPage, pinTap(action))
            // Even a request decided before it went (a pin tapped a moment earlier) starts nothing.
            val earlier = requestFor(action.copy(blocked = null))
            assertEquals(Fired.Failed("not started: ${taskerLine(status)}"), runBlocking { kind.fire(earlier) })
            assertEquals(0, opener.opened.get())
        }
    }

    @Test
    fun aShortcutTheAppNoLongerOffersStaysGreyedAndSaysSo() {
        assertEquals("Haven no longer offers this shortcut", shortcutLine(ShortcutState.Gone, "Haven"))
        assertEquals("opens only while this launcher is the home app", shortcutLine(ShortcutState.NotHome, "Haven"))
        assertNull(shortcutLine(ShortcutState.Ready, "Haven"))
        val opener = FakeOpener<ShortcutCommand>()
        val kind = shortcuts(opener)
        val kept = kind.store.add(ShortcutCommand("", "server", "com.example/.Main#0", "Haven", "session-1"))
        opener.look = Look(each = mapOf(kept.id to shortcutLine(ShortcutState.Gone, "Haven")!!))
        kind.refresh()
        val action = kind.action(kept)
        assertEquals("Haven no longer offers this shortcut", action.blocked)
        assertTrue(tap(action) is Tap.Wait)
        // Still listed: it stays in place until the owner removes it.
        assertEquals(listOf("app shortcuts"), kind.sections(null).map { it.title })
        assertTrue(kind.pinned(kept.id, "server") is Pinned.Known)
        assertEquals(0, opener.opened.get())
    }

    @Test
    fun theShortcutOpenerReadsWhatThePhoneSays() {
        val answers = mutableMapOf<String, Result<Boolean?>>()
        var home = true
        val started = mutableListOf<String>()
        val phone = object : ShortcutAccess {
            override val available get() = home
            override fun enabled(appKey: String, shortcutId: String) = answers.getValue(shortcutId)
            override fun start(appKey: String, shortcutId: String) = home.also { if (it) started += shortcutId }
        }
        val opener = ShortcutOpener(phone)
        fun chosen(id: String) = ShortcutCommand(id, id, "com.example/.Main#0", "Haven", id)
        answers["ready"] = Result.success(true)
        answers["dropped"] = Result.success(null)
        answers["disabled"] = Result.success(false)
        answers["locked"] = Result.failure(IllegalStateException())
        val look = opener.look(listOf("ready", "dropped", "disabled", "locked").map(::chosen))
        assertNull(look.all)
        assertEquals(
            mapOf(
                "dropped" to "Haven no longer offers this shortcut",
                "disabled" to "Haven no longer offers this shortcut",
                "locked" to shortcutLine(ShortcutState.Unreadable, "Haven"),
            ),
            look.each,
        )
        assertEquals(Fired.Done("opened"), opener.open(chosen("ready")))
        // Not the home app: every shortcut greys with one line for them all, and none starts.
        home = false
        assertEquals(shortcutLine(ShortcutState.NotHome, "Haven"), opener.look(listOf(chosen("ready"))).all)
        assertTrue(opener.open(chosen("ready")) is Fired.Failed)
        assertEquals(listOf("ready"), started)
    }

    @Test
    fun aTaskMadeGuardedWhileThePhoneIsAskedIsNotStartedFromAPlainTap() {
        val opened = java.util.concurrent.atomic.AtomicInteger()
        lateinit var kind: CommandActions<TaskerTask>
        val opener = object : Opener<TaskerTask> {
            // The owner saves it as guarded while the phone is being asked.
            override fun look(commands: List<TaskerTask>): Look {
                commands.singleOrNull()?.let { if (!it.guarded) kind.store.edit(it.copy(guarded = true)) }
                return Look()
            }
            override fun open(command: TaskerTask): Fired {
                opened.incrementAndGet()
                return Fired.Done("sent to tasker")
            }
        }
        kind = tasks(opener)
        val kept = kind.store.add(TaskerTask("", "evening"))
        val request = requestFor(kind.action(kept, Look()))
        assertEquals(Fired.Failed(CommandActions.CHANGED), runBlocking { kind.fire(request) })
        assertEquals(0, opened.get())
    }

    @Test
    fun aLinksSchemeIsOpenedInLowerCaseAndTheRestAsTyped() {
        assertEquals("https://Example.org/Path?Token=AbC", openedAddress("  HTTPS://Example.org/Path?Token=AbC "))
        assertEquals("myapp:Open/Session", openedAddress("MyApp:Open/Session"))
    }

    @Test
    fun aLinkIsKeptSealedAndShownWithItsSecretsHidden() {
        val address = "https://user:pa55@hooks.example.org:8443/run/s3cret-token?key=abc#frag"
        val kind = links(FakeOpener())
        kind.added(LinkCommand("", "door", address, guarded = true))
        val kept = values.map["commands:links"]!!
        for (secret in listOf("s3cret-token", "pa55", "key=abc", "hooks.example.org", "door")) assertFalse(secret, kept.contains(secret))
        assertFalse(kept.contains(address.reversed()))
        // A fresh list, as after a restart, opens it again whole.
        val again = links(FakeOpener())
        again.store.load()
        assertEquals(address, again.store.items.value!!.single().address)
        assertFalse(again.store.items.value!!.single().toString().contains("s3cret"))
        // Shown with everything after the scheme and host hidden.
        assertEquals("https://hooks.example.org:8443/…", shownLink(address))
        assertEquals("https://example.org", shownLink("https://example.org"))
        assertEquals("https://example.org/…", shownLink("https://example.org/"))
        assertEquals("haven://host/…", shownLink("haven://host/session/42"))
        assertEquals("myapp:…", shownLink("myapp:open?id=7&token=x"))
        assertEquals("https://example.org/…", shownLink("https://secret@example.org"))
    }

    @Test
    fun onlyAddressesAnAppCanOpenAreTaken() {
        assertNull(linkProblem("home", "https://example.org/x"))
        assertNull(linkProblem("server", "haven://open/session-1"))
        assertNull(linkProblem("thing", "myapp:do?x=1"))
        assertEquals(CommandForm.NO_NAME, linkProblem(" ", "https://example.org"))
        assertEquals(CommandForm.NO_ADDRESS, linkProblem("a", " "))
        assertEquals(CommandForm.BAD_ADDRESS, linkProblem("a", "example.org"))
        assertEquals(CommandForm.BAD_ADDRESS, linkProblem("a", "https:"))
        assertEquals(CommandForm.BAD_ADDRESS, linkProblem("a", "https://exa mple.org"))
        // Any scheme an installed app handles is taken; guarded is how to keep one from firing by accident.
        for (scheme in listOf("tel:123", "SMS:123", "mailto:a@b.c", "geo:0,0")) assertNull(scheme, linkProblem("a", scheme))
    }

    @Test
    fun theFiringRulesHoldForEveryNewKind() {
        val taskOpener = FakeOpener<TaskerTask>()
        val shortcutOpener = FakeOpener<ShortcutCommand>()
        val linkOpener = FakeOpener<LinkCommand>()
        val kinds = listOf(
            tasks(taskOpener) to { guarded: Boolean -> TaskerTask("", "t$guarded", guarded) },
            shortcuts(shortcutOpener) to { guarded: Boolean -> ShortcutCommand("", "s$guarded", "a/.M#0", "App", "id", guarded) },
            links(linkOpener) to { guarded: Boolean -> LinkCommand("", "l$guarded", "https://example.org/$guarded", guarded) },
        )
        for ((kind, make) in kinds) {
            @Suppress("UNCHECKED_CAST")
            kind as CommandActions<Command>
            val plain = kind.added(make(false))
            val guarded = kind.added(make(true))
            // Plain fires on a tap and from a pin; guarded never does, only from the confirmation's hold.
            assertTrue(tap(plain) is Tap.Fire)
            assertTrue(pinTap(plain) is PinTap.Fire)
            assertTrue(tap(guarded) is Confirmation)
            assertSame(PinTap.OpenPage, pinTap(guarded))
            assertEquals(Fired.Done("opened"), runBlocking { kind.fire(afterHold(tap(guarded) as Confirmation, null)) })
            // Made guarded after the tap was decided: not started.
            val decided = (pinTap(plain) as PinTap.Fire).request
            kind.store.edit(edited(kind.store.items.value!!.first { it.id == plain.key }))
            assertEquals(Fired.Failed(CommandActions.NOW_GUARDED), runBlocking { kind.fire(decided) })
        }
        assertEquals(1, taskOpener.opened.get())
        assertEquals(1, shortcutOpener.opened.get())
        assertEquals(1, linkOpener.opened.get())
    }

    // The same command made guarded.
    private fun edited(command: Command) = when (command) {
        is TaskerTask -> command.copy(guarded = true)
        is ShortcutCommand -> command.copy(guarded = true)
        is LinkCommand -> command.copy(guarded = true)
        else -> error("unknown")
    }

    @Test
    fun aDoubleTapStartsACommandOnceAndAFailureIsNeverRetried() {
        val scope = TestScope(StandardTestDispatcher())
        val opener = object : Opener<LinkCommand> {
            var opened = 0
            override fun look(commands: List<LinkCommand>) = Look()
            override fun open(command: LinkCommand): Fired {
                opened++
                return Fired.Failed("no app on this phone opens this address")
            }
        }
        val kind = CommandActions(
            "link", "link", "links", "open",
            SealedList(values, FakeBox(), "commands:links", LinkCommand.serializer(), LinkCommand::id, { it, id -> it.copy(id = id) }),
            opener,
        ) { shownLink(it.address) }
        val action = kind.added(LinkCommand("", "x", "nothing://here"))
        val firer = ActionFirer(scope, showMillis = 1000) { listOf(kind) }
        assertTrue(firer.fire(requestFor(action)))
        assertFalse(firer.fire(requestFor(action)))
        scope.runCurrent()
        assertEquals("no app on this phone opens this address", firer.feedback.value[action.id]?.line)
        scope.advanceUntilIdle()
        assertEquals(1, opener.opened)
    }

    @Test
    fun aPinToANewKindFollowsItsList() {
        val kind = tasks(FakeOpener())
        val sources = listOf<ActionSource>(kind)
        // Before the list is opened a pin is not known, and not gone either.
        assertTrue(pinned(Pin.Action("tasker:1", "evening"), sources) is Pinned.Opens)
        val action = kind.added(TaskerTask("", "evening"))
        val known = pinned(Pin.Action(action.id, "old name"), sources) as Pinned.Known
        assertEquals("evening", known.action.name)
        kind.store.remove(action.key)
        assertSame(Pinned.Gone, pinned(Pin.Action(action.id, "evening"), sources))
        // While the list cannot be read the pin stays, saying why.
        val broken = MapValues().apply { put("commands:links", "cannot be opened") }
        val unreadable = links(FakeOpener(), broken).apply { store.load() }
        assertEquals(Pinned.Unavailable("x", "the saved links could not be read on this phone"), unreadable.pinned("1", "x"))
        assertEquals(emptyList<Section>(), unreadable.sections(null))
    }

    @Test
    fun webHooksKeptBeforeLoadUnchanged() {
        val box = FakeBox()
        val old = MapValues().apply {
            put(WebHookStore.KEY, box.seal("""[{"id":"a1","name":"lights","address":"https://example.org/x","method":"POST","body":"{}","headers":"X: y","guarded":true}]"""))
        }
        val store = WebHookStore(old, box).apply { load() }
        val hook = store.hooks.value!!.single()
        assertEquals("a1", hook.id)
        assertEquals("POST", hook.method)
        assertTrue(hook.guarded)
        assertFalse(store.unreadable.value)
    }
}
