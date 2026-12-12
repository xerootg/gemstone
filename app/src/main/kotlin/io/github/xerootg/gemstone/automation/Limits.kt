package io.github.xerootg.gemstone.automation

import okhttp3.Call
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * The clock every time limit on actions and their reads runs on: [now] reads it, and [after]
 * ends what ran out. One clock for both, passed in rather than read from the phone where a limit
 * is set, so a limit runs out only when this clock says so; a test moves it by hand.
 */
interface ActionTime {
    /** Milliseconds on a clock that only moves forward; only differences between readings mean anything. */
    fun now(): Long

    /** Runs [action] once [millis] have passed on this clock (at once for none), unless the handle is closed first. */
    fun after(millis: Long, action: () -> Unit): AutoCloseable

    companion object {
        /** The phone's own clock, for everything but tests. */
        val System: ActionTime = SystemTime
    }
}

private object SystemTime : ActionTime {
    // One thread for every limit: what it runs only cancels a call, which returns at once.
    private val timer = ScheduledThreadPoolExecutor(1) { Thread(it, "action-limits").apply { isDaemon = true } }
        .apply { removeOnCancelPolicy = true }

    override fun now() = System.nanoTime() / 1_000_000

    override fun after(millis: Long, action: () -> Unit): AutoCloseable {
        val task = timer.schedule(action, millis.coerceAtLeast(0), TimeUnit.MILLISECONDS)
        return AutoCloseable { task.cancel(false) }
    }
}

/**
 * A time limit for one action or read, shared by every request it makes, so trying a second
 * address or following a redirect never stretches it. It runs on [time].
 */
class Deadline(private val millis: Long, val time: ActionTime) {
    private val start = time.now()

    /** How much of the limit is left, never below zero. */
    fun left(): Long = (millis - (time.now() - start)).coerceAtLeast(0)

    /** A limit for a part of this one: at most [cap] of what is left. */
    fun part(cap: Long): Deadline = Deadline(minOf(cap, left()), time)
}

/**
 * [base] made to give up on its own once [deadline] runs out, connecting within [connect] at
 * most, and bound to [binding]'s network when there is one. The limits run on the deadline's own
 * clock, not OkHttp's: a call still going once one ends is cancelled, and fails as a timeout
 * wherever it was, the body included, so an action that was on its way still fails as one that
 * may have arrived.
 */
fun timed(base: OkHttpClient, deadline: Deadline, connect: Long = Long.MAX_VALUE, binding: Binding? = null): OkHttpClient {
    val watches: MutableMap<Call, Watch> = Collections.synchronizedMap(WeakHashMap())
    val builder = base.newBuilder()
        // None of OkHttp's own: they would run on the phone's clock whatever the deadline's is.
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .connectTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            val watch = Watch(chain.call(), deadline, connect).also { watches[chain.call()] = it }
            val response = try {
                chain.proceed(chain.request())
            } catch (e: IOException) {
                watch.close()
                throw watch.failure(e)
            }
            // The limit holds until the body is read and closed.
            val body = response.body ?: return@addInterceptor response.also { watch.close() }
            response.newBuilder().body(WatchedBody(body, watch)).build()
        }
        // Network interceptors run once the connection is there.
        .addNetworkInterceptor { chain ->
            watches[chain.call()]?.connected()
            chain.proceed(chain.request())
        }
    return (binding?.bind(builder) ?: builder).build()
}

// One call's limits: the whole of what is left of the deadline, and the time to connect.
private class Watch(call: Call, deadline: Deadline, connect: Long) : AutoCloseable {
    @Volatile private var ended = false
    private val whole = deadline.time.after(deadline.left()) { end(call) }
    private val connecting = if (connect < deadline.left()) deadline.time.after(connect) { end(call) } else null

    private fun end(call: Call) {
        ended = true
        call.cancel()
    }

    fun connected() {
        connecting?.close()
    }

    /** [e] as the call ending says it: a timeout once a limit ended it, so the cause is kept beneath it. */
    fun failure(e: IOException): IOException = if (ended) InterruptedIOException("timeout").apply { initCause(e) } else e

    override fun close() {
        whole.close()
        connecting?.close()
    }
}

// A body read under its call's limits, which end once it is closed.
private class WatchedBody(private val body: ResponseBody, private val watch: Watch) : ResponseBody() {
    private val source: BufferedSource = object : ForwardingSource(body.source()) {
        override fun read(sink: Buffer, byteCount: Long): Long = try {
            super.read(sink, byteCount)
        } catch (e: IOException) {
            throw watch.failure(e)
        }

        override fun close() {
            watch.close()
            super.close()
        }
    }.buffer()

    override fun contentType(): MediaType? = body.contentType()

    override fun contentLength(): Long = body.contentLength()

    override fun source(): BufferedSource = source
}
