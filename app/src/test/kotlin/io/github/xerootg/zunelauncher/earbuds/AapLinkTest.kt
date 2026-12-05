package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Aap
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

    private val accepted = hex("01 00 04 00 00 00 01 00 03 00 04 00 B1 E1 04 00 51 E2")
    private val refused = hex("01 00 04 00 01 00 01 00 03 00 04 00 B1 E1 04 00 51 E2")
    private val identity = ByteArray(16) { 0x11 }
    private val encryption = ByteArray(16) { 0x22 }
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
        assertEquals(1, failureLine(failed.why, ChannelSdk).lines().size)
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
        // Nothing can be changed then, and every row says so in the same one line.
        val blocked = settingGroups(EarbudModel.AirPodsPro2, EarbudsAccess.Granted, true, failed, ChannelSdk)
            .flatMap { it.rows }.map { it.blocked }.toSet()
        assertEquals(setOf(failureLine(LinkFailure.NoAnswer, ChannelSdk)), blocked)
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
        link.set(BudSetting.ConversationAwareness, 0)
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
        link.set(BudSetting.AllowOff, 1)
        link.open({ set }, Heard())
        runBlocking { withTimeout(5_000) { while (set.written.size < Aap.opening.size) delay(10) } }
        link.set(BudSetting.AllowOff, 1)
        link.setMode(ListeningMode.Off)
        link.close()
        link.set(BudSetting.AllowOff, 1)
        Thread.sleep(100)
        assertEquals(Aap.opening.size, set.written.size)
        assertTrue(link.state.value == LinkState.Closed)
    }
}
