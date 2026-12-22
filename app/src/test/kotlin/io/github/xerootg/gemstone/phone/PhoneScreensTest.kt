package io.github.xerootg.gemstone.phone

import android.Manifest
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Looper
import android.telephony.SmsManager
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.platform.ViewRootForTest
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.rememberPivotState
import io.github.xerootg.gemstone.ui.settleScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * The phone's pages composed for real, as its own activity shows them: what each section lists,
 * what a tap does there, and that the calls' screens draw and press their keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class, qualifiers = "w411dp-h891dp")
class PhoneScreensTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Shown {
        lateinit var navigator: GemNavigator<PhonePage>
        lateinit var pivot: PivotState
    }

    private var controller: ActivityController<ComponentActivity>? = null

    private val context: Context = RuntimeEnvironment.getApplication()

    private val app get() = context.applicationContext as GemApp

    private val telecom get() = shadowOf(context.getSystemService(android.telecom.TelecomManager::class.java))

    @Before
    fun tidy() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun gone() {
        controller?.pause()?.stop()?.destroy()
        InCallHub.reset()
    }

    /** The phone's pages in the shell, as the phone's own activity shows them. */
    private fun compose(): Shown {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        val shown = Shown()
        built.get().setContent(screen.recomposer) {
            val scope = rememberCoroutineScope()
            val navigator = remember { GemNavigator<PhonePage>(scope, PhonePage.Phone()) { it.motion } }
            val pivot = rememberPivotState { Tabs.size }
            shown.navigator = navigator
            shown.pivot = pivot
            val back: () -> Unit = { navigator.pop() }
            Box(Modifier.fillMaxSize()) {
                GemShell(
                    app,
                    remember { OverlayState() },
                    { _, _ -> },
                    LocalBack provides back,
                    LocalFinish provides { navigator.finish() },
                ) {
                    GemNavHost(navigator) { page -> PhonePageContent(page, app, pivot) { navigator.push(it) } }
                }
            }
        }
        settleScreen(built)
        return shown
    }

    /** A call screen in the shell, for the call the hub holds now. */
    private fun callScreen(): ActivityController<ComponentActivity> {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer) {
            val on by InCallHub.call.collectAsState()
            on?.let { CallScreenContent(app, it) }
        }
        settleScreen(built)
        return built
    }

    private fun move(shown: Shown, section: PhoneSection) {
        screen.launch { shown.pivot.scrollTo(section.ordinal) }
        settleScreen(controller!!)
    }

    private fun open(shown: Shown, page: PhonePage) {
        screen.launch { shown.navigator.push(page) }
        settleScreen(controller!!)
    }

    /** Every node a screen reader stops on, in reading order. */
    private fun <T : Activity> nodes(controller: ActivityController<T>): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return walk(find(controller.get().window.decorView)!!.semanticsOwner.rootSemanticsNode)
    }

    /** The controls on the screen, inside it. A twist keeps the pages either side composed, off the screen, out. */
    private fun <T : Activity> controls(controller: ActivityController<T>): List<SemanticsNode> {
        val width = controller.get().window.decorView.width.toFloat()
        return nodes(controller).filter { SemanticsActions.OnClick in it.config && it.boundsInRoot.left >= 0f && it.boundsInRoot.left < width }
    }

    private fun SemanticsNode.words(): String = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }.orEmpty()

    private fun SemanticsNode.said(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("").orEmpty()

    private fun <T : Activity> control(controller: ActivityController<T>, words: String): SemanticsNode =
        controls(controller).single { it.words().startsWith(words) }

    private fun <T : Activity> button(controller: ActivityController<T>, description: String): SemanticsNode =
        controls(controller).single { it.said() == description }

    private fun tap(node: SemanticsNode) {
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settleScreen(controller!!)
    }

    /** The number Telecom was last asked to call. */
    private fun <T : Activity> placed(controller: ActivityController<T>): Uri? =
        telecom.lastOutgoingCall?.address

    @Test
    fun theHistoryListsTheLogsWithTheLastOneUnderTheStrip() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALL_LOG)
        val shown = compose()
        app.phone.history.readNow()
        app.phone.history.loaded(
            listOf(
                CallEntry(1, "2075550123", CallKind.Outgoing, 1000L, 64, "mobile", "Caroline"),
                CallEntry(2, "2075550456", CallKind.Missed, 900L, 0, null, null),
            ),
        )
        settleScreen(controller!!)
        move(shown, PhoneSection.History)
        val seen = nodes(controller!!).map { it.words() }.filter { it.isNotBlank() }
        assertTrue(seen.joinToString(" | "), seen.any { it.startsWith("Caroline") })
        // A row merges its title and its line into one spoken word: look inside it.
        assertTrue(seen.any { it.contains("outgoing, mobile") })
        assertTrue(seen.any { it.contains("missed,") })
        assertTrue(seen.any { it.startsWith("last: Caroline, outgoing") })
    }

    @Test
    fun aTapOnARowCallsItBack() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALL_LOG)
        val shown = compose()
        app.phone.history.readNow()
        app.phone.history.loaded(listOf(CallEntry(1, "2075550123", CallKind.Outgoing, 1000L, 64, "mobile", "Caroline")))
        settleScreen(controller!!)
        move(shown, PhoneSection.History)
        tap(control(controller!!, "Caroline"))
        assertEquals(Uri.fromParts("tel", "2075550123", null), placed(controller!!))
    }

    @Test
    fun missedOnlyFiltersTheHistory() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CALL_LOG)
        val shown = compose()
        app.phone.history.readNow()
        app.phone.history.loaded(
            listOf(
                CallEntry(1, "2075550123", CallKind.Outgoing, 1000L, 64, "mobile", "Caroline"),
                CallEntry(2, "2075550456", CallKind.Missed, 900L, 0, null, null),
            ),
        )
        settleScreen(controller!!)
        move(shown, PhoneSection.History)
        tap(control(controller!!, "missed calls only"))
        assertTrue(nodes(controller!!).map { it.words() }.joinToString(" | "), nodes(controller!!).none { it.words() == "Caroline" })
        // Only the missed one stays, its line saying so; a tap again shows every call.
        assertTrue(nodes(controller!!).any { it.words().contains("missed,") })
        assertTrue(nodes(controller!!).none { it.words().contains("outgoing, mobile") })
        tap(control(controller!!, "missed calls only"))
        assertTrue(nodes(controller!!).any { it.words().startsWith("Caroline") })
    }

    @Test
    fun theRowsForWhatStandsInTheWayGoOnceItIsSeenTo() {
        val shown = compose()
        move(shown, PhoneSection.History)
        assertTrue(nodes(controller!!).any { it.words().startsWith("answer calls here") })
        // The phone: once this launcher is it, the row goes.
        org.robolectric.shadows.ShadowRoleManager.addRoleHolder(
            android.app.role.RoleManager.ROLE_DIALER,
            context.packageName,
            android.os.UserHandle.getUserHandleForUid(android.os.Process.myUid()),
        )
        controller!!.pause()
        controller!!.resume()
        settleScreen(controller!!)
        assertTrue(nodes(controller!!).none { it.words().startsWith("answer calls here") })
    }

    @Test
    fun theKeypadTypesWhoTheNumberBelongsToAndCalls() {
        val shown = compose()
        move(shown, PhoneSection.Keypad)
        for (digit in listOf("2", "0", "7", "5", "5", "5", "0", "1", "2", "3")) {
            tap(control(controller!!, digit))
        }
        assertTrue(nodes(controller!!).any { it.words() == "2075550123" })
        tap(button(controller!!, "call"))
        assertEquals(Uri.fromParts("tel", "2075550123", null), placed(controller!!))
    }

    @Test
    fun holdOneCallsTheVoicemail() {
        telecom.setVoicemailNumber(null, "+1207555900")
        val shown = compose()
        move(shown, PhoneSection.Keypad)
        val one = control(controller!!, "1")
        one.config[SemanticsActions.OnLongClick].action!!.invoke()
        assertEquals(Uri.fromParts("tel", "+1207555900", null), placed(controller!!))
    }

    @Test
    fun speedDialCallsAndItsPickerFillsTheNextSlot() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.READ_CONTACTS)
        app.phone.directorySeen(listOf(DirectoryEntry("Damian", listOf("mobile" to "2075550123"))))
        app.phone.addSpeedSlot(SpeedSlot("Mom", "home", "2075550100"))
        val shown = compose()
        move(shown, PhoneSection.SpeedDial)
        tap(control(controller!!, "Mom"))
        assertEquals("the speed dial row calls", Uri.fromParts("tel", "2075550100", null), placed(controller!!))
        // The picker gives the next slot a person, and comes back to the twist.
        tap(button(controller!!, "add to speed dial"))
        tap(control(controller!!, "Damian"))
        move(shown, PhoneSection.SpeedDial)
        assertTrue(nodes(controller!!).any { it.words().startsWith("Damian") })
        // And the row the picker made calls its person.
        tap(control(controller!!, "Damian"))
        assertEquals("the picked slot calls", Uri.fromParts("tel", "2075550123", null), placed(controller!!))
    }

    @Test
    fun theCallsScreensPressTheirKeysOnTheCall() {
        val link = RecordingLink("2075550123")
        InCallHub.begin(link, "Caroline", incoming = true)
        callScreen()
        // Incoming: answer, decline and a reply, with no hold while it waits.
        assertTrue(nodes(controller!!).any { it.words() == "answer" })
        assertTrue(nodes(controller!!).none { it.words() == "hold" })
        tap(control(controller!!, "answer"))
        assertEquals(listOf("answer"), link.pressed)
        // On the call: the keys, the tones of its keypad, and the end key that puts it down.
        tap(control(controller!!, "hold"))
        tap(control(controller!!, "mute"))
        tap(control(controller!!, "show the keypad"))
        tap(control(controller!!, "5"))
        assertEquals(listOf("answer", "hold", "mute", "5"), link.pressed)
        tap(control(controller!!, "end call"))
        assertEquals(listOf("answer", "hold", "mute", "5", "end"), link.pressed)
        // The end key put the call down on the link; Telecom's word clears what the screens show.
        assertTrue(link.pressed.contains("end"))
    }

    @Test
    fun anIncomingCallWithTextsAllowedOffersTheReplies() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.SEND_SMS)
        app.phone.refreshTexts()
        val link = RecordingLink("2075550123")
        InCallHub.begin(link, "Caroline", incoming = true)
        callScreen()
        tap(control(controller!!, "reply: On my way"))
        val sent = shadowOf(SmsManager.getDefault()).lastSentTextMessageParams
        assertEquals("2075550123", sent?.destinationAddress)
        assertEquals("On my way", sent?.text)
        // A reply answers with the text and puts the call down: the link heard the decline.
        assertTrue("reply: " + link.pressed, link.pressed.contains("decline"))
    }

    /** A call that writes down every key pressed on it. */
    private class RecordingLink(private val callNumber: String) : CallLink {
        val pressed = ArrayList<String>()

        override val number: String get() = callNumber

        override fun answer() {
            pressed.add("answer")
        }

        override fun decline() {
            pressed.add("decline")
        }

        override fun end() {
            pressed.add("end")
        }

        override fun hold(held: Boolean) {
            pressed.add("hold")
        }

        override fun mute(muted: Boolean) {
            pressed.add("mute")
        }

        override fun speaker(on: Boolean) {
            pressed.add("speaker")
        }

        override fun tone(c: Char) {
            pressed.add(c.toString())
        }
    }
}
