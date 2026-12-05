package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Rating
import io.github.xerootg.zunelauncher.media.Ratings
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The owner's optional sign-in to the YouTube Music catalogue, which lives as long as the app,
 * whether the catalogue is switched on or not, so it can always be signed out of.
 *
 * The session is a key to the owner's Google account. It is kept only sealed (in [values], under a
 * key [box] holds in the phone's key store), opened into memory off the main thread when first
 * needed, and goes only into the signed calls of this package's clients. Signing out, switching
 * the catalogue off, or the service no longer accepting it deletes it from the phone, clears what
 * the browser view keeps ([clearBrowser]), and drops every answer and rating that came from it.
 *
 * While signed in, the account keeps ratings itself: songs' likes and dislikes go to it and are
 * read back from its liked songs and from every signed answer that shows a song's rating.
 */
class YtMusicAccount internal constructor(
    private val values: KeyValues,
    private val box: SecretBox,
    private val client: (YtSessionHolder) -> YtMusicClient,
    private val phoneRatings: suspend () -> Map<String, Rating>,
    private val clearBrowser: () -> Unit,
    private val scope: CoroutineScope,
) {
    /** Where the sign-in stands, for the settings page. */
    sealed interface State {
        /** The sealed session is still being opened. */
        data object Opening : State

        /** Used anonymously; [line] says why when the service signed the session out. */
        data class SignedOut(val line: String? = null) : State
        data class SignedIn(val name: String) : State
    }

    /** The question asked once after signing in, when the phone holds ratings of this catalogue's songs. */
    data class RatingOffer(val count: Int, val sending: Boolean = false)

    /** What this package's clients find the session through. */
    internal val holder: YtSessionHolder = object : YtSessionHolder {
        override val generation: Int get() = _generation
        override suspend fun session() = this@YtMusicAccount.session()
        override fun rejected(session: YtSession) = this@YtMusicAccount.rejected(session)
        override fun heard(answer: JsonObject, generation: Int) = this@YtMusicAccount.heard(answer, generation)
    }

    private val calls = client(holder)
    private val opening = Mutex()

    // Written only under [this]; read anywhere.
    @Volatile private var session: YtSession? = null
    @Volatile private var opened = false
    @Volatile private var _generation = 0

    private val _state = MutableStateFlow<State>(State.Opening)
    val state: StateFlow<State> = _state

    private val _signedIn = MutableStateFlow(false)
    val signedIn: StateFlow<Boolean> = _signedIn

    // Goes up with every change of session, for shelves that read again when it does.
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    // The account's own ratings of songs, by video id, as last read or set.
    private var votes: Map<String, Rating> = emptyMap()
    private val _ratings = MutableStateFlow(Ratings.None)

    /** The account's ratings of this catalogue's songs; every song neutral while signed out. */
    val ratings: StateFlow<Ratings> = _ratings

    private val _offer = MutableStateFlow<RatingOffer?>(null)
    val offer: StateFlow<RatingOffer?> = _offer

    private val _offerLine = MutableStateFlow<String?>(null)

    /** How sending the phone's ratings went, once it has. */
    val offerLine: StateFlow<String?> = _offerLine

    private var offered: Map<String, Rating> = emptyMap()
    private val votesRead = AtomicBoolean(false)

    // The session generation whose liked songs are being read, and the ratings set meanwhile; under [this].
    private var readingFor = -1
    private var setSince: Map<String, Rating> = emptyMap()
    private val forgetters = CopyOnWriteArrayList<() -> Unit>()

    init {
        scope.launch { session() }
    }

    internal suspend fun session(): YtSession? {
        if (opened) return session
        return opening.withLock {
            if (!opened) {
                val sealed = values.get(KEY)
                val found = sealed?.let { box.open(it) }?.let(YtSession::decode)
                // One that cannot be opened again (the key store was reset) is of no use: it goes.
                if (sealed != null && found == null) values.put(KEY, null)
                synchronized(this) {
                    if (!opened) {
                        session = found
                        opened = true
                        publish(if (found == null) State.SignedOut() else State.SignedIn(found.name))
                    }
                }
            }
            session
        }
    }

    /**
     * Finishes signing in with the browser view's [cookieHeader] for the service's page: keeps
     * only the cookies a signed call needs, proves them by asking the account's name, and only
     * then seals them. Null when it worked, otherwise the one line why not. The header is not
     * kept anywhere else; the caller clears the browser view's copy whatever happens.
     */
    suspend fun signIn(cookieHeader: String?): String? = withContext(Dispatchers.IO) { proveAndSeal(cookieHeader) }

    private suspend fun proveAndSeal(cookieHeader: String?): String? {
        val cookies = YtSession.cookiesOf(cookieHeader)
        if (cookies[YtMusicInterface.SIGNING_COOKIE].isNullOrEmpty()) return NEEDS_UPDATE
        val name = try {
            calls.accountName(YtSession(cookies, ""))
        } catch (e: YtMusicException) {
            return when (e.kind) {
                YtMusicException.Kind.Unreachable -> UNREACHABLE
                YtMusicException.Kind.SignedOut -> DID_NOT_TAKE
                YtMusicException.Kind.Refused -> REFUSED
                YtMusicException.Kind.Changed -> NEEDS_UPDATE
            }
        }
        val signed = YtSession(cookies, name)
        try {
            values.put(KEY, box.seal(YtSession.encode(signed)))
        } catch (e: Exception) {
            // The key store can refuse (locked, reset, or broken on some phones).
            return CANNOT_SAVE
        }
        synchronized(this) {
            session = signed
            opened = true
            changed(State.SignedIn(name))
        }
        askOffer()
        loadVotes(again = true)
        return null
    }

    /** Signs out: deletes the session from the phone and the browser view, and goes back to anonymous use. */
    fun signOut() {
        synchronized(this) {
            values.put(KEY, null)
            session = null
            opened = true
            changed(State.SignedOut())
        }
        clearBrowser()
    }

    /** Signs out only where there is something to sign out of: the catalogue was switched off. */
    fun signOutIfSignedIn() {
        if (session != null || values.get(KEY) != null) signOut()
    }

    private fun rejected(session: YtSession) {
        synchronized(this) {
            // Once only: a second call turned down with the same session finds it already gone.
            if (this.session !== session) return
            values.put(KEY, null)
            this.session = null
            changed(State.SignedOut(DROPPED))
        }
    }

    private fun heard(answer: JsonObject, generation: Int) {
        val found = YtMusicParser.votes(answer)
        if (found.isEmpty()) return
        synchronized(this) {
            if (generation != _generation) return
            votes = votes + found
            publishRatings()
        }
    }

    /**
     * Reads the account's liked songs, for the ratings: the first time always, after that only
     * [again]. A read that fails leaves the ratings as they were and is not tried again by itself.
     */
    fun loadVotes(again: Boolean) {
        val generation = synchronized(this) {
            if (session == null || (!again && votesRead.get()) || readingFor == _generation) return
            setSince = emptyMap()
            readingFor = _generation
            _generation
        }
        scope.launch {
            try {
                val liked = likedSongs()
                synchronized(this@YtMusicAccount) {
                    if (generation != _generation) return@launch
                    // The list is the truth about likes; dislikes are known only as they are seen
                    // or set, and a rating set while the list was read stands over it.
                    votes = votes.filterValues { it == Rating.Disliked } + liked.associateWith { Rating.Liked } + setSince
                    publishRatings()
                }
                votesRead.set(true)
            } catch (e: YtMusicException) {
                // Left as it was: the next page opening or pull asks again.
            } finally {
                synchronized(this@YtMusicAccount) { if (readingFor == generation) readingFor = -1 }
            }
        }
    }

    // Every liked song's id, as far as one list inside a thing goes anywhere.
    private suspend fun likedSongs(): List<String> {
        val ids = ArrayList<String>()
        var page = YtMusicParser.library(calls.browse(YtMusicInterface.LIKED_SONGS, signed = true))
        var reads = 0
        while (true) {
            page.items.filterIsInstance<YtSong>().mapTo(ids) { it.videoId }
            val token = page.more?.takeIf { page.items.isNotEmpty() && ids.size < LIKED_LIMIT && reads++ < LIKED_READS } ?: break
            page = YtMusicParser.libraryMore(calls.browseMore(token, signed = true))
        }
        return ids.distinct()
    }

    /**
     * Sets the account's rating of [videoId]. Null when it was saved; otherwise why not, and
     * [ratings] still shows what the account last said. Once begun it finishes even if the caller
     * goes away; it is never tried again by itself.
     */
    suspend fun rate(videoId: String, rating: Rating): SourceTrouble? = withContext(NonCancellable) {
        val generation = _generation
        try {
            calls.rate(videoId, rating)
            synchronized(this@YtMusicAccount) {
                if (generation == _generation) {
                    votes = if (rating == Rating.Neutral) votes - videoId else votes + (videoId to rating)
                    setSince = setSince + (videoId to rating)
                    publishRatings()
                }
            }
            null
        } catch (e: YtMusicException) {
            when (e.kind) {
                YtMusicException.Kind.Unreachable -> SourceTrouble.Unreachable
                YtMusicException.Kind.SignedOut -> SourceTrouble.SignedOut
                else -> SourceTrouble.Failed
            }
        }
    }

    /** Asks the account's rating of the song [videoId] as it starts to play, while signed in. */
    fun check(videoId: String) {
        if (session == null) return
        scope.launch {
            try {
                calls.next(videoId, signed = true)
            } catch (e: YtMusicException) {
                // The heart keeps what was known.
            }
        }
    }

    /** The owner's answer to the offer to send the phone's ratings to the account. */
    enum class OfferAnswer { Yes, No, NotNow }

    /**
     * Answers [offer]. Only [OfferAnswer.Yes] sends anything, each rating once, and how that went
     * is [offerLine]; yes and no are remembered, so the question is never asked again, while
     * "not now" asks again at the next sign-in.
     */
    fun answer(answer: OfferAnswer) {
        val waiting = _offer.value ?: return
        if (waiting.sending) return
        when (answer) {
            OfferAnswer.NotNow -> _offer.value = null
            OfferAnswer.No -> {
                values.put(OFFER_ANSWERED, "no")
                _offer.value = null
            }
            OfferAnswer.Yes -> {
                values.put(OFFER_ANSWERED, "yes")
                _offer.value = waiting.copy(sending = true)
                val sending = offered
                scope.launch {
                    val sent = sending.count { (videoId, rating) -> rate(videoId, rating) == null }
                    _offer.value = null
                    _offerLine.value = if (sent == sending.size) "sent ${countOf(sent)} to your account" else "sent $sent of ${countOf(sending.size)}; the rest could not be sent"
                }
            }
        }
    }

    // After a sign-in: the phone's ratings of this catalogue's songs, offered unless asked before.
    private suspend fun askOffer() {
        if (values.get(OFFER_ANSWERED) != null) return
        val held = phoneRatings().filterValues { it != Rating.Neutral }
        if (held.isEmpty() || session == null) return
        offered = held
        _offer.value = RatingOffer(held.size)
    }

    /** Calls [forget] whenever the session comes or goes, until the returned call stops it. */
    internal fun onChange(forget: () -> Unit): () -> Unit {
        forgetters += forget
        return { forgetters -= forget }
    }

    // Called under [this]: a new session or none. Nothing answered for the old one is used again.
    private fun changed(next: State) {
        _generation++
        votes = emptyMap()
        votesRead.set(false)
        offered = emptyMap()
        _offer.value = null
        _offerLine.value = null
        calls.forget()
        forgetters.forEach { it() }
        publish(next)
        _revision.value++
    }

    private fun publish(next: State) {
        _state.value = next
        _signedIn.value = next is State.SignedIn
        // After the state, so a screen reading which songs can be rated sees the new answer.
        publishRatings()
    }

    // Always a new value, so whoever combines ratings asks again who keeps each song's.
    private fun publishRatings() {
        val now = votes
        _ratings.value = Ratings { id -> if (id.source == YtMusicSource.NAME && id.kind == MediaId.Kind.Track) now[id.key] ?: Rating.Neutral else Rating.Neutral }
    }

    private fun countOf(n: Int) = if (n == 1) "1 rating" else "$n ratings"

    companion object {
        private const val KEY = "ytmusic:session"
        private const val OFFER_ANSWERED = "ytmusic:offer"
        private const val LIKED_LIMIT = 5_000
        private const val LIKED_READS = 50

        const val DROPPED = "signed out by the service: sign in again"
        const val NEEDS_UPDATE = "this provider needs an update"
        const val UNREACHABLE = "cannot reach the service: check that the phone is online, then sign in again"
        const val DID_NOT_TAKE = "the sign-in did not finish: sign in again"
        const val REFUSED = "the service answered with an error: sign in again later"
        const val CANNOT_SAVE = "the sign-in worked, but this phone could not store it safely: try again"
    }
}
