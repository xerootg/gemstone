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

    /** Keeps [text] as the answer to the call [key], received now. */
    fun write(key: String, text: String) = files.write(key, "${clock()}\n$text".toByteArray())

    /** Lets every answer go: the account is gone. */
    fun clear() = files.clear()

    companion object {
        /** How much room one server's kept answers take at most. */
        const val LIMIT_BYTES = 16L shl 20
    }
}

/**
 * Carried by a server call made through [ServerCalls]: [keptOnly] is the failure the server last
 * gave while calls still fail at once for it, so a call then answers only from what is kept and
 * goes nowhere; [savedAt] and [trouble] say a kept answer stood in, and why.
 */
class KeptWatch(val keptOnly: ServerException?) : AbstractCoroutineContextElement(KeptWatch) {
    companion object Key : CoroutineContext.Key<KeptWatch>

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
 * with [parse], the text kept once it reads well. When the server cannot be reached the text kept
 * last time is read instead, if there is one, and the call's [KeptWatch] is told; while calls to
 * the server fail at once, only what is kept is read and nothing is fetched.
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

// The only troubles kept answers stand in for: the server could not be reached, for whatever reason.
private fun outOfReach(trouble: SourceTrouble) = trouble == SourceTrouble.Offline || trouble == SourceTrouble.Unreachable
