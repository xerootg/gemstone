package io.github.xerootg.gemstone.sources

import io.github.xerootg.gemstone.data.HashedFiles
import io.github.xerootg.gemstone.media.SourceTrouble
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * A server's answers to the calls its lists are read with, as last received, kept on the phone so
 * the lists can still be shown while the server cannot be reached: the phone offline, or the
 * server down. Only reads are kept, never what a call changes, and only answers that hold no
 * sign-in. Each is kept with when it came, so a screen can say how old it is. Storage is only
 * touched off the main thread.
 */
class KeptAnswers(private val files: HashedFiles, private val clock: () -> Long = System::currentTimeMillis) {
    /** An answer as it was kept, and when it came. */
    class Kept(val text: String, val savedAt: Long)

    /** The answer kept for the call [key], or null. */
    fun read(key: String): Kept? {
        val bytes = files.read(key) ?: return null
        val text = bytes.toString(Charsets.UTF_8)
        val newline = text.indexOf('\n')
        val savedAt = text.substring(0, newline.coerceAtLeast(0)).toLongOrNull() ?: return null
        return Kept(text.substring(newline + 1), savedAt)
    }

    @Volatile
    private var cleared = false

    /** Keeps [text] as the answer to the call [key], received now; nothing once [clear]ed. */
    fun write(key: String, text: String) {
        if (!cleared) files.write(key, "${clock()}\n$text".toByteArray())
    }

    /** Lets every answer go, and keeps none written after: the account is gone. */
    fun clear() {
        cleared = true
        files.clear()
    }

    companion object {
        /** How much room one server's kept answers take at most. */
        const val LIMIT_BYTES = 16L shl 20
    }
}

/**
 * Carried by a server call made through [ServerCalls]: [keptOnly] is the failure the server last
 * gave while calls still fail at once for it, so a call then answers only from what is kept and
 * goes nowhere; [savedAt] and [trouble] say a kept answer stood in, and why. A kept answer saved
 * before [changedAt], when the server was last told of a change, may lack it, so it is not shown
 * ahead of the server's. [owed] are the fetches still due for kept answers shown at once; none is
 * owed while [settled], the server's answer having just been fetched and kept.
 */
class KeptWatch(val keptOnly: ServerException?, val changedAt: Long = 0, val settled: Boolean = false) : AbstractCoroutineContextElement(KeptWatch) {
    companion object Key : CoroutineContext.Key<KeptWatch>

    /** A fetch due for a kept answer saved at [savedAt] that was shown in its place: true when the server's answer differs. */
    class Owed(val savedAt: Long, val fetch: suspend () -> Boolean)

    private val _owed = ArrayList<Owed>()

    val owed: List<Owed> get() = synchronized(this) { _owed.toList() }

    /** A kept answer saved at [savedAt] was shown at once; [fetch] brings the server's own, later. */
    fun owe(savedAt: Long, fetch: suspend () -> Boolean) = synchronized(this) { _owed += Owed(savedAt, fetch) }

    @Volatile
    var savedAt: Long? = null
        private set

    @Volatile
    var trouble: SourceTrouble? = null
        private set

    /** A kept answer saved at [at] stood in for one the server could not give, for [why]. */
    fun served(at: Long, why: SourceTrouble) = synchronized(this) {
        savedAt = savedAt?.let { minOf(it, at) } ?: at
        trouble = why
    }
}

/** Fails at once, without asking the server, while calls to it fail at once; for calls whose answers are never kept. */
suspend fun failFast() {
    currentCoroutineContext()[KeptWatch]?.keptOnly?.let { throw it }
}

/**
 * The answer to the call [key] (null for one that is never kept): fetched with [fetch] and read
 * with [parse], the text kept once it reads well. Made through [ServerCalls], a call with a kept
 * answer is given that at once, so no list waits on the server to show, and the fetch is owed to
 * the call's [KeptWatch], which has it made afterwards. When the server cannot be reached the
 * text kept last time is read instead, if there is one, and the call's [KeptWatch] is told; while
 * calls to the server fail at once, only what is kept is read and nothing is fetched.
 */
suspend fun <T> KeptAnswers?.through(key: String?, fetch: suspend () -> String, parse: (String) -> T): T {
    val watch = currentCoroutineContext()[KeptWatch]
    watch?.keptOnly?.let { failure ->
        // A refused sign-in, an untrusted certificate or an error answer is no reason to show what was kept.
        if (!outOfReach(failure.trouble)) throw failure
        val kept = key?.let { k -> this?.let { withContext(Dispatchers.IO) { it.read(k) } } } ?: throw failure
        return parse(kept.text).also { watch.served(kept.savedAt, failure.trouble) }
    }
    if (this == null || key == null) return parse(fetch())
    if (watch != null) {
        val kept = withContext(Dispatchers.IO) { read(key) }
        val shown = kept?.takeIf { it.savedAt >= watch.changedAt }?.let { runCatching { parse(it.text) } }
        if (kept != null && shown != null && shown.isSuccess) {
            if (watch.settled) return shown.getOrThrow()
            watch.owe(kept.savedAt) {
                val text = fetch()
                parse(text)
                withContext(Dispatchers.IO) { write(key, text) }
                text != kept.text
            }
            return shown.getOrThrow()
        }
    }
    val text = try {
        fetch()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val trouble = (e as? ServerException)?.trouble ?: sourceTroubleOf(e)
        if (!outOfReach(trouble)) throw e
        val kept = withContext(Dispatchers.IO) { read(key) } ?: throw e
        return parse(kept.text).also { watch?.served(kept.savedAt, trouble) }
    }
    return parse(text).also { withContext(Dispatchers.IO) { write(key, text) } }
}

/** The only troubles kept answers stand in for: the server could not be reached, for whatever reason. */
internal fun outOfReach(trouble: SourceTrouble) = trouble == SourceTrouble.Offline || trouble == SourceTrouble.Unreachable
