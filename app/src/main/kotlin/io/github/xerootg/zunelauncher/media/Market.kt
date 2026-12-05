package io.github.xerootg.zunelauncher.media

/**
 * A catalogue the marketplace shows: a place to discover music and apps. Each provider has an
 * [id], unique among providers, and the [name] the owner knows it by, which heads its part of
 * every shelf. What it can do is a set of capabilities, each of which may be absent; within one,
 * any call it does not answer says [MarketTrouble.NotOffered], which is the default.
 *
 * Every call is a suspending call that stops when its caller is cancelled (a page left, a row
 * scrolled away) and never throws for ordinary trouble: it answers with what it found or with
 * the one reason it could not. Long lists are asked for a [PageAsk] at a time.
 *
 * Anything that can be played resolves to a [Playable], the type the player and now playing
 * take songs from the library as. It carries no credentials: where its address needs a sign-in
 * it is a [LateAddress], made real by its source only as it loads.
 * Pictures are artwork strings as anywhere else, read through the artwork loader.
 */
interface MarketProvider {
    val id: String
    val name: String

    val music: MusicShelves? get() = null
    val details: MusicDetails? get() = null
    val search: MusicSearch? get() = null
    val apps: AppShelves? get() = null
}

/** The music shelves: what is new, a few picks, the charts, and the genres with what is in each. */
interface MusicShelves {
    suspend fun newReleases(page: PageAsk): MarketResult<MarketPage<MarketAlbum>> = NotOffered
    suspend fun picks(page: PageAsk): MarketResult<MarketPage<MarketAlbum>> = NotOffered
    suspend fun topAlbums(page: PageAsk): MarketResult<MarketPage<MarketAlbum>> = NotOffered
    suspend fun topSongs(page: PageAsk): MarketResult<MarketPage<MarketSong>> = NotOffered
    suspend fun genres(page: PageAsk): MarketResult<MarketPage<MarketGenre>> = NotOffered
    suspend fun genreAlbums(genre: MarketGenre, page: PageAsk): MarketResult<MarketPage<MarketAlbum>> = NotOffered
    suspend fun genreSongs(genre: MarketGenre, page: PageAsk): MarketResult<MarketPage<MarketSong>> = NotOffered
}

/** One album with its songs, and one song with what it links to. */
interface MusicDetails {
    suspend fun album(key: String): MarketResult<MarketAlbumDetails> = NotOffered
    suspend fun song(key: String): MarketResult<MarketSong> = NotOffered
}

/** Search by words, in three kinds of result. */
interface MusicSearch {
    suspend fun albums(query: String, page: PageAsk): MarketResult<MarketPage<MarketAlbum>> = NotOffered
    suspend fun artists(query: String, page: PageAsk): MarketResult<MarketPage<MarketArtist>> = NotOffered
    suspend fun songs(query: String, page: PageAsk): MarketResult<MarketPage<MarketSong>> = NotOffered
}

/**
 * Apps: the named lists the catalogue keeps (new, updated, and so on), the apps on each, one
 * app's details and screenshots, and installing it. [install] hands the app to the phone's own
 * installer, which asks the owner; it answers once that is under way.
 */
interface AppShelves {
    suspend fun lists(): MarketResult<List<MarketAppList>> = NotOffered
    suspend fun apps(list: MarketAppList, page: PageAsk): MarketResult<MarketPage<MarketApp>> = NotOffered
    suspend fun app(key: String): MarketResult<MarketAppDetails> = NotOffered
    suspend fun screenshots(key: String, page: PageAsk): MarketResult<MarketPage<String>> = NotOffered
    suspend fun install(key: String): MarketResult<Unit> = NotOffered
}

/** [count] items from place [from] of a long list. */
data class PageAsk(val from: Int = 0, val count: Int = PAGE) {
    companion object {
        /** How many a shelf asks for at a time. */
        const val PAGE = 40
    }
}

/**
 * One page of a list, and whether there is more after it. [next] is where the next page starts
 * in the provider's own count, for a provider that leaves out some of what it was given (so its
 * places run ahead of the items shown); null means right after the items given.
 */
data class MarketPage<out T>(val items: List<T>, val more: Boolean, val next: Int? = null)

/** What a call found, or the one reason it could not. */
sealed interface MarketResult<out T> {
    data class Found<T>(val value: T) : MarketResult<T>
    data class Refused(val trouble: MarketTrouble) : MarketResult<Nothing>
}

/** The answer of every call a provider does not offer. */
val NotOffered = MarketResult.Refused(MarketTrouble.NotOffered)

/** Why a provider could not answer; each is one plain line on screen, after the provider's name. */
enum class MarketTrouble(val line: String) {
    Unreachable("cannot be reached right now; tap to try again"),
    SignedOut("not signed in: sign in again in settings, under media sources"),
    NotOffered("does not offer this"),
    Failed("answered with an error; tap to try again"),
}

/** How a provider can be asked again after [trouble]: anything but a call it does not offer. */
val MarketTrouble.retryable: Boolean get() = this == MarketTrouble.Unreachable || this == MarketTrouble.Failed

/**
 * An album in a catalogue. [key] names it to its provider. [year] and [songCount] are null and
 * zero when not known.
 */
data class MarketAlbum(
    val key: String,
    val title: String,
    val artist: String,
    val artwork: String?,
    val year: Int? = null,
    val songCount: Int = 0,
)

/**
 * A song in a catalogue. [track] is the song as the player takes it, null for one that cannot
 * be played from here; [albumKey] names its album to the provider; [artistLink] is its artist
 * in the owner's library, whose page can open, when known.
 */
data class MarketSong(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val artwork: String?,
    val albumKey: String? = null,
    val track: Playable? = null,
    val artistLink: Artist? = null,
)

/** An artist in a catalogue; [artist] is set when their page in the owner's library can open. */
data class MarketArtist(val key: String, val name: String, val picture: String?, val artist: Artist? = null)

data class MarketGenre(val key: String, val name: String)

data class MarketAlbumDetails(val album: MarketAlbum, val songs: List<MarketSong>)

/** One of an app catalogue's named lists. */
data class MarketAppList(val key: String, val name: String)

/** An app in a list: its name, who publishes it, and its icon. */
data class MarketApp(val key: String, val name: String, val publisher: String, val icon: String?)

/** One app in full. [installed] says it is on the phone already, which install then updates. */
data class MarketAppDetails(
    val app: MarketApp,
    val version: String,
    val description: String,
    val copyright: String,
    val installed: Boolean = false,
)
