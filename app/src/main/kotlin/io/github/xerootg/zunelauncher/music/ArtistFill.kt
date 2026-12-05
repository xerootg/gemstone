package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.ArtistInfo
import io.github.xerootg.zunelauncher.media.ArtistNames
import io.github.xerootg.zunelauncher.media.CatalogueAnswer
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketArtistDetails
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.RelatedArtist
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.media.Track

/**
 * What the artist's own source said of them: whether it keeps such things at all ([knows]),
 * whether it has [answered] yet, and its [info], null in an answer it could not give, with the
 * source's [trouble] when the whole source is in trouble.
 */
class SourceSide(val knows: Boolean, val answered: Boolean, val info: ArtistInfo?, val trouble: SourceTrouble?) {
    val failed: Boolean get() = knows && answered && info == null
}

/**
 * What the catalogues said: whether any switched on can look artists up at all ([offered]), and
 * their answers, null while they are being asked.
 */
class CatalogueSide(val offered: Boolean, val answers: List<CatalogueAnswer>?) {
    val asking: Boolean get() = offered && answers == null

    /** Each catalogue that knows the artist, with what it knows, in the catalogues' order. */
    val known: List<Pair<MarketProvider, MarketArtistDetails>> get() = answers.orEmpty().mapNotNull { a -> a.details?.let { a.provider to it } }

    /** The first catalogue that could not answer, and why. */
    val refused: Pair<MarketProvider, MarketTrouble>? get() =
        answers.orEmpty().firstNotNullOfOrNull { a -> (a.result as? MarketResult.Refused)?.let { a.provider to it.trouble } }
}

/** What one section about the artist shows. */
sealed interface Fill<out T> {
    /**
     * Something to show, and the name of the catalogue it came from; null when from the artist's
     * own source. [partly] when only some of it came from there, the rest from the source.
     */
    data class Shown<T>(val value: T, val from: String?, val partly: Boolean = false) : Fill<T>
    data object Loading : Fill<Nothing>

    /** The artist's source could not be read; asking again may help. */
    data class SourceFailed(val trouble: SourceTrouble?) : Fill<Nothing>

    /** The catalogue [name] could not answer, and nothing else could fill the section. */
    data class CatalogueFailed(val name: String, val trouble: MarketTrouble) : Fill<Nothing>

    /** Nobody has it; [line] says so and what would fill it. */
    data class Missing(val line: String) : Fill<Nothing>
}

/**
 * The artist page's sections about the artist, put together from their own source and the
 * catalogues. The source always wins: a catalogue fills only what the source cannot, and only
 * once the source has answered, so the page never shows a catalogue's biography and then swaps
 * it for the server's.
 */
object ArtistFill {
    /** The section with what the source has ([fromSource]), else the first catalogue's ([fromCatalogue]); [what] names it when nobody has it. */
    fun <T : Any> section(
        source: SourceSide,
        catalogue: CatalogueSide,
        what: String,
        fromSource: (ArtistInfo) -> T?,
        fromCatalogue: (MarketArtistDetails) -> T?,
    ): Fill<T> {
        if (source.knows && !source.answered) return Fill.Loading
        source.info?.takeIf { source.knows }?.let(fromSource)?.let { return Fill.Shown(it, null) }
        catalogue.known.firstNotNullOfOrNull { (provider, details) -> fromCatalogue(details)?.let { Fill.Shown(it, provider.name) } }?.let { return it }
        return nobody(source, catalogue, what)
    }

    /**
     * The pictures: the source's and the first catalogue's that has any, together, the source's
     * first. The source's show as soon as they are in, and the catalogue's join them when it answers.
     */
    fun pictures(source: SourceSide, catalogue: CatalogueSide): Fill<List<String>> {
        if (source.knows && !source.answered) return Fill.Loading
        val own = source.info?.takeIf { source.knows }?.pictures.orEmpty()
        val more = catalogue.known.firstOrNull { (_, details) -> details.pictures.isNotEmpty() }
        if (own.isNotEmpty() || more != null) {
            return Fill.Shown(own + more?.second?.pictures.orEmpty().map { it.largest }, more?.first?.name, partly = more != null && own.isNotEmpty())
        }
        return nobody(source, catalogue, "no pictures")
    }

    /** The picture behind the page: the source's first, else the first catalogue's; null while the source is still asked. */
    fun backdrop(source: SourceSide, catalogue: CatalogueSide): String? {
        if (source.knows && !source.answered) return null
        return source.info?.takeIf { source.knows }?.pictures?.firstOrNull()
            ?: catalogue.known.firstNotNullOfOrNull { (_, details) -> details.pictures.firstOrNull()?.largest }
    }

    /**
     * A catalogue's related artists, each linked to the owner's own artist of that name. The
     * library lists an artist once per source that has them, so more than one of a name is the
     * owner's own copies of one artist, not strangers: the one in the source named [prefer] (the
     * page's own) is taken, else the first.
     */
    fun related(details: MarketArtistDetails, library: List<Artist>, prefer: String? = null): List<RelatedArtist> =
        details.related.map { RelatedArtist(it.name, it.picture, owned(it.name, library, prefer)) }

    private fun owned(name: String, library: List<Artist>, prefer: String?): Artist? {
        val named = library.filter { ArtistNames.same(name, it.name) }
        return named.firstOrNull { it.id.source == prefer } ?: named.firstOrNull()
    }

    /** The catalogue's albums of the artist that the owner does not have, under the first catalogue with any. */
    fun albums(catalogue: CatalogueSide, owned: List<Album>?): Store<MarketAlbum> =
        store(catalogue, owned, { it.albums }) { album, details, mine ->
            mine.any { ArtistNames.same(it.title, album.title) && ArtistNames.same(it.artist, album.artist.ifBlank { details.name }) }
        }

    /** The catalogue's best-known songs of the artist that the owner does not have, as for [albums]. */
    fun songs(catalogue: CatalogueSide, owned: List<Track>?): Store<MarketSong> =
        store(catalogue, owned, { it.songs }) { song, details, mine ->
            mine.any { ArtistNames.same(it.title, song.title) && ArtistNames.same(it.artist, song.artist.ifBlank { details.name }) }
        }

    // The first catalogue with something the owner does not have; while the catalogues or the
    // owner's own list are still being read, it is loading; a catalogue that could not answer
    // shows why only when no other knows the artist.
    private fun <T, O> store(
        catalogue: CatalogueSide,
        owned: List<O>?,
        items: (MarketArtistDetails) -> List<T>,
        isOwned: (T, MarketArtistDetails, List<O>) -> Boolean,
    ): Store<T> {
        if (!catalogue.offered) return Store.None
        if (catalogue.answers == null || owned == null) return Store.Loading
        val known = catalogue.known
        for ((provider, details) in known) {
            val fresh = items(details).filterNot { isOwned(it, details, owned) }
            if (fresh.isNotEmpty()) return Store.Shown(provider, fresh)
        }
        if (known.isNotEmpty()) return Store.None
        return catalogue.refused?.let { (provider, trouble) -> Store.Failed(provider, trouble) } ?: Store.None
    }

    // Nobody filled the section: why, with the source's own trouble first, then a catalogue's,
    // then that nobody knows, saying what would fill it.
    private fun nobody(source: SourceSide, catalogue: CatalogueSide, what: String): Fill<Nothing> {
        if (catalogue.asking) return Fill.Loading
        if (source.failed) return Fill.SourceFailed(source.trouble)
        catalogue.refused?.let { (provider, trouble) -> return Fill.CatalogueFailed(provider.name, trouble) }
        return Fill.Missing(missingLine(what, catalogue.offered))
    }

    /** What a section nobody can fill says: what it lacks, and what would fill it. */
    fun missingLine(what: String, catalogueOn: Boolean): String =
        if (catalogueOn) {
            "$what. a music server that knows this artist fills this in"
        } else {
            "$what. a music server that knows this artist, or a catalogue switched on in settings, fills this in"
        }
}

/** The catalogue's part of the albums or songs section. */
sealed interface Store<out T> {
    /** No catalogue knows the artist, or has nothing the owner lacks: no heading at all. */
    data object None : Store<Nothing>
    data object Loading : Store<Nothing>
    data class Shown<T>(val provider: MarketProvider, val items: List<T>) : Store<T>
    data class Failed(val provider: MarketProvider, val trouble: MarketTrouble) : Store<Nothing>
}
