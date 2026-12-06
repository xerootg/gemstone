package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Aap
import io.github.xerootg.zunelauncher.earbuds.capod.Battery
import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The opening sequence and what follows, against a scripted set. */
class AapLinkTest {
    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // The opening answer and the key answer as captured from AirPods Pro 3 in CAPod's own session
    // tests (https://github.com/d4rken-org/capod, GPL v3); see third_party/capod/NOTICE.
    private val accepted = hex("01 00 04 00 00 00 01 00 03 00 00 00 00 00 00 00 00 00")
    private val refused = hex("01 00 04 00 01 00 01 00 03 00 04 00 B1 E1 04 00 51 E2")
    private val identity = hex("7C 64 9F C2 6C C1 07 2F 07 A2 BD 34 3A FA 8B A1")
    private val encryption = hex("A3 52 94 92 78 52 5F F0 95 E3 A6 C7 10 32 29 8B")
    private val keys = hex("04 00 04 00 31 00 02 01 00 10 00") + identity + hex("04 00 10 00") + encryption
    private val inEar = hex("04 00 04 00 06 00 00 00")
    private val cancelling = hex("04 00 04 00 09 00 0D 02 00 00 00")
    private val conversationOn = hex("04 00 04 00 09 00 28 01 00 00 00")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

    /**
     * A set that answers each frame written to it with [answer]: the frames it sends back, or null
     * to drop the connection there. Everything written is kept, in order.
     */
    private class ScriptedSet(private val answer: (ByteArray) -> List<ByteArray>?) : AapChannel {
        val written: MutableList<ByteArray> = Collections.synchronizedList(mutableListOf())
        private val inbox = LinkedBlockingQueue<ByteArray>()
        @Volatile private var closed = false

        override fun connect() {
            if (closed) throw IOException("closed")
        }

        override fun write(frame: ByteArray) {
            if (closed) throw IOException("closed")
            written += frame
            val reply = answer(frame)
            if (reply == null) close() else inbox.addAll(reply)
        }

        override fun read(buffer: ByteArray): Int {
            while (true) {
                if (closed) return -1
                val frame = inbox.poll(20, TimeUnit.MILLISECONDS) ?: continue
                frame.copyInto(buffer)
                return frame.size
            }
        }

        override fun close() {
            closed = true
        }

        fun count(frame: ByteArray) = synchronized(written) { written.count { it.contentEquals(frame) } }
    }

    private class Heard : LinkListener {
        @Volatile var identity: ByteArray? = null
        @Volatile var encryption: ByteArray? = null
        @Volatile var model: String? = null

        override fun onModelNumber(number: String) {
            model = number
        }

        override fun onKeys(identity: ByteArray?, encryption: ByteArray?) {
            this.identity = identity
            this.encryption = encryption
        }
    }

    // A whole set: it takes the session, then reports being worn, its mode and a setting, and hands over its keys.
    private fun willingSet() = ScriptedSet { frame ->
        when {
            frame.contentEquals(Aap.open) -> listOf(accepted)
            frame.contentEquals(Aap.initExt) -> listOf(inEar, cancelling, conversationOn)
            frame.contentEquals(Aap.keyRequest) -> listOf(keys)
            else -> emptyList()
        }
    }

    private fun waitFor(link: AapLink, test: (LinkState) -> Boolean): LinkState = runBlocking {
        withTimeout(5_000) { link.state.first(test) }
    }

    @Test
    fun theOpeningIsSentInOrderBeforeAnythingElse() {
        val set = willingSet()
        val link = AapLink(scope)
        link.open({ set }, Heard())
        waitFor(link) { it is LinkState.Open && it.settings.isNotEmpty() }
        assertEquals(Aap.opening.map { it.toList() }, set.written.take(Aap.opening.size).map { it.toList() })
        assertEquals(Aap.opening.size, set.written.size)
    }

    @Test
    fun aWillingSetOpensReportsItsSettingsAndHandsOverItsKeys() {
        val heard = Heard()
        val link = AapLink(scope)
        link.open({ willingSet() }, heard)
        val open = waitFor(link) { it is LinkState.Open && it.mode != null && it.settings.isNotEmpty() } as LinkState.Open
        assertEquals(ListeningMode.NoiseCancelling, open.mode)
        assertEquals(mapOf(BudSetting.ConversationAwareness to 1), open.settings)
        assertEquals(true, open.anyInEar)
        runBlocking { withTimeout(5_000) { while (heard.encryption == null) delay(10) } }
        assertArrayEquals(identity, heard.identity)
        assertArrayEquals(encryption, heard.encryption)
    }

    @Test
    fun aSetThatRefusesTheSessionFailsInOneLine() {
        val set = ScriptedSet { if (it.contentEquals(Aap.open)) listOf(refused) else emptyList() }
        val link = AapLink(scope)
        link.open({ set }, Heard())
        val failed = waitFor(link) { it is LinkState.Failed } as LinkState.Failed
        assertEquals(LinkFailure.NoAnswer, failed.why)
        assertEquals(1, failureLine(failed.why).lines().size)
    }

    @Test
    fun aSetThatDropsTheConnectionAtTheKeyRequestFailsInOneLine() {
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.keyRequest) -> null
                frame.contentEquals(Aap.open) -> listOf(accepted)
                else -> emptyList()
            }
        }
        val heard = Heard()
        val link = AapLink(scope)
        link.open({ set }, heard)
        val failed = waitFor(link) { it is LinkState.Failed } as LinkState.Failed
        assertEquals(LinkFailure.NoAnswer, failed.why)
        assertNull(heard.identity)
        // Nothing can be changed then: one line says so, and every row only greys.
        assertEquals(failureLine(LinkFailure.NoAnswer), settingsLine(EarbudModel.AirPodsPro2, EarbudsAccess.Granted, true, failed, 37))
        val rows = settingGroups(EarbudModel.AirPodsPro2, EarbudsAccess.Granted, true, failed, 37).flatMap { it.rows }
        assertEquals(setOf(failureLine(LinkFailure.NoAnswer)), rows.map { it.blocked }.toSet())
        assertTrue(rows.all { it.saidAbove })
    }

    @Test
    fun aSetThatKeepsItsKeysStillWorks() {
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.open) -> listOf(accepted)
                frame.contentEquals(Aap.initExt) -> listOf(inEar, conversationOn)
                else -> emptyList()
            }
        }
        val heard = Heard()
        val link = AapLink(scope)
        link.open({ set }, heard)
        waitFor(link) { it is LinkState.Open && it.settings.isNotEmpty() }
        assertNull(heard.identity)
        assertNull(heard.encryption)
        link.set(listOf(BudSetting.ConversationAwareness to 0))
        val frame = Aap.set(BudSetting.ConversationAwareness, 0)
        runBlocking { withTimeout(5_000) { while (set.count(frame) == 0) delay(10) } }
        Thread.sleep(200)
        assertEquals(1, set.count(frame))
        assertEquals(0, (link.state.value as LinkState.Open).settings[BudSetting.ConversationAwareness])
    }

    @Test
    fun aSetThatNeverAnswersFailsInTime() {
        val link = AapLink(scope, answerMs = 200)
        link.open({ ScriptedSet { emptyList() } }, Heard())
        val failed = waitFor(link) { it is LinkState.Failed } as LinkState.Failed
        assertEquals(LinkFailure.NoAnswer, failed.why)
    }

    @Test
    fun aPhoneThatWillNotMakeTheChannelSaysSo() {
        val link = AapLink(scope)
        link.open({ null }, Heard())
        assertEquals(LinkState.Failed(LinkFailure.PhoneCannot), waitFor(link) { it is LinkState.Failed })
    }

    @Test
    fun nothingIsSentBeforeTheSetHasAnsweredOrAfterClosing() {
        val set = ScriptedSet { emptyList() }
        val link = AapLink(scope)
        link.set(listOf(BudSetting.AllowOff to 1))
        link.open({ set }, Heard())
        runBlocking { withTimeout(5_000) { while (set.written.size < Aap.opening.size) delay(10) } }
        link.set(listOf(BudSetting.AllowOff to 1))
        link.setMode(ListeningMode.Off)
        link.close()
        link.set(listOf(BudSetting.AllowOff to 1))
        Thread.sleep(100)
        assertEquals(Aap.opening.size, set.written.size)
        assertTrue(link.state.value == LinkState.Closed)
    }

    @Test
    fun settingsASetNeverReportsAreSentOnceEachTapAndInOrder() {
        // The willing set reports noise control and one other setting, never the mode cycle,
        // "off among the modes" or adaptive strength.
        val set = willingSet()
        val link = AapLink(scope)
        link.open({ set }, Heard(), sent = mapOf(BudSetting.ModeCycle to 0x07))
        val open = waitFor(link) { it is LinkState.Open && it.settings.size > 1 } as LinkState.Open
        // The value last sent from this phone stands in for what the set never says.
        assertEquals(0x07, open.settings[BudSetting.ModeCycle])
        val pro2 = EarbudModel.AirPodsPro2
        val groups = settingGroups(pro2, EarbudsAccess.Granted, true, open, 37).associateBy { it.setting }
        val strength = groups.getValue(BudSetting.AdaptiveStrength).rows.first()
        assertNull(groups.getValue(BudSetting.AllowOff).rows.first().blocked)
        // Disallowing off strikes it from the cycle first, then turns it off; then one strength tap.
        assertTrue(link.set(changes(pro2, BudSetting.AllowOff, 0, open.settings)))
        assertTrue(link.set(changes(pro2, BudSetting.AdaptiveStrength, strength.value, (link.state.value as LinkState.Open).settings)))
        val expected = listOf(
            hex("04 00 04 00 09 00 1A 06 00 00 00"),
            hex("04 00 04 00 09 00 34 02 00 00 00"),
            Aap.set(BudSetting.AdaptiveStrength, strength.value),
        )
        runBlocking { withTimeout(5_000) { while (set.written.size < Aap.opening.size + expected.size) delay(10) } }
        Thread.sleep(200)
        assertEquals(expected.map { it.toList() }, set.written.drop(Aap.opening.size).map { it.toList() })
        val after = (link.state.value as LinkState.Open).settings
        assertEquals(0x06, after[BudSetting.ModeCycle])
        assertEquals(0, after[BudSetting.AllowOff])
    }

    @Test
    fun choicesReadBackLateFillInOnlyWhatIsNotKnown() {
        val link = AapLink(scope)
        link.open({ willingSet() }, Heard(), sent = mapOf(BudSetting.AllowOff to 0))
        // Read back from the store while the connection opens, and again once it is open.
        link.recall(mapOf(BudSetting.ModeCycle to 0x07, BudSetting.AllowOff to 1))
        val open = waitFor(link) { it is LinkState.Open && it.settings.size > 2 } as LinkState.Open
        assertEquals(0x07, open.settings[BudSetting.ModeCycle])
        assertEquals(0, open.settings[BudSetting.AllowOff])
        link.recall(mapOf(BudSetting.AdaptiveStrength to 25, BudSetting.ModeCycle to 0x0E))
        val after = (link.state.value as LinkState.Open).settings
        assertEquals(25, after[BudSetting.AdaptiveStrength])
        assertEquals(0x07, after[BudSetting.ModeCycle])
    }

    @Test
    fun forgettingDropsTheUnreportedChoicesWithoutSendingAnything() {
        val set = willingSet()
        val link = AapLink(scope)
        link.open({ set }, Heard(), sent = mapOf(BudSetting.ModeCycle to 0x07, BudSetting.AllowOff to 1))
        waitFor(link) { it is LinkState.Open && it.settings.size > 2 }
        link.forgetUnreported()
        Thread.sleep(100)
        assertEquals(mapOf(BudSetting.ConversationAwareness to 1), (link.state.value as LinkState.Open).settings)
        assertEquals(Aap.opening.size, set.written.size)
    }

    // A set that passes over the first key request, as one may that is sent before it has taken
    // the session, and answers the second.
    @Test
    fun keysUnansweredAreAskedForOnceMore() {
        var asked = 0
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.open) -> listOf(accepted)
                frame.contentEquals(Aap.keyRequest) -> if (++asked == 2) listOf(keys) else emptyList()
                else -> emptyList()
            }
        }
        val heard = Heard()
        val said = Collections.synchronizedList(mutableListOf<String>())
        val link = AapLink(scope, keyRetryMs = 50, log = { said += it })
        link.open({ set }, heard)
        runBlocking { withTimeout(5_000) { while (heard.encryption == null) delay(10) } }
        assertArrayEquals(identity, heard.identity)
        assertEquals(2, set.count(Aap.keyRequest))
        assertEquals(
            listOf("key request sent", "no key reply yet, key request sent again", "key reply received: identity key present, encryption key present"),
            said.toList(),
        )
        // Once is enough: a set that will not hand them over is not asked again and again.
        Thread.sleep(200)
        assertEquals(2, set.count(Aap.keyRequest))
    }

    @Test
    fun keysAnsweredAreNotAskedForAgain() {
        val set = willingSet()
        val heard = Heard()
        val link = AapLink(scope, keyRetryMs = 50)
        link.open({ set }, heard)
        runBlocking { withTimeout(5_000) { while (heard.encryption == null) delay(10) } }
        Thread.sleep(200)
        assertEquals(1, set.count(Aap.keyRequest))
    }

    @Test
    fun theSetsBatteryReportsAreKeptPartByPart() {
        val inCase = hex("04 00 04 00 04 00 03 04 01 50 05 01 02 01 4F 05 01 08 01 30 01 01")
        val leftOnly = hex("04 00 04 00 04 00 01 04 01 4E 02 01")
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.open) -> listOf(accepted)
                frame.contentEquals(Aap.initExt) -> listOf(inCase, leftOnly)
                else -> emptyList()
            }
        }
        val link = AapLink(scope)
        link.open({ set }, Heard())
        val open = waitFor(link) { it is LinkState.Open && it.batteries?.left?.percent == 78 } as LinkState.Open
        assertEquals(Battery(78, false), open.batteries?.left)
        assertEquals(Battery(79, true), open.batteries?.right)
        assertEquals(Battery(48, true), open.batteries?.case)
    }

    @Test
    fun aPartTheSetCannotReachLosesItsReading() {
        val inCase = hex("04 00 04 00 04 00 03 04 01 50 05 01 02 01 4F 05 01 08 01 30 01 01")
        val caseGone = hex("04 00 04 00 04 00 03 02 01 4D 02 01 04 01 50 02 01 08 01 00 04 01")
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.open) -> listOf(accepted)
                frame.contentEquals(Aap.initExt) -> listOf(inCase, caseGone)
                else -> emptyList()
            }
        }
        val link = AapLink(scope)
        link.open({ set }, Heard())
        val open = waitFor(link) { it is LinkState.Open && it.batteries?.left?.percent == 80 && it.batteries?.right?.percent == 77 } as LinkState.Open
        assertNull(open.batteries?.case)
    }

    @Test
    fun aFrameWithTheNotedCommandIsLoggedByItsIdAlone() {
        val noted = hex("04 00 04 00 32 00 01 AB CD EF")
        val set = ScriptedSet { frame ->
            when {
                frame.contentEquals(Aap.open) -> listOf(accepted, noted, noted, keys)
                else -> emptyList()
            }
        }
        val said = Collections.synchronizedList(mutableListOf<String>())
        val link = AapLink(scope, log = { said += it })
        val heard = Heard()
        link.open({ set }, heard)
        // Frames are read in order, so once the keys after them are heard both noted frames have been.
        runBlocking { withTimeout(5_000) { while (heard.encryption == null) delay(10) } }
        assertEquals(listOf("unhandled frame: command 0x32"), said.filter { it.startsWith("unhandled") })
        assertTrue(said.none { it.contains("ab cd ef", ignoreCase = true) || it.contains("abcdef", ignoreCase = true) })
    }
}
