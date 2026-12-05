package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.Album
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.ArtistInfo
import io.github.xerootg.zunelauncher.media.CatalogueAnswer
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketArtist
import io.github.xerootg.zunelauncher.media.MarketArtistDetails
import io.github.xerootg.zunelauncher.media.MarketPicture
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.RelatedArtist
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.media.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArtistFillTest {
    private class Catalogue(override val id: String, override val name: String) : MarketProvider

    private val store = Catalogue("store", "Store")
    private val other = Catalogue("other", "Other")

    private fun details(
        description: String = "From the store.",
        pictures: List<String> = listOf("store-1"),
        related: List<String> = emptyList(),
        albums: List<String> = emptyList(),
        songs: List<String> = emptyList(),
    ) = MarketArtistDetails(
        "Air",
        description,
        pictures.map { MarketPicture(listOf("$it-small", it)) },
        related.map { MarketArtist(it, it, null) },
        albums.map { MarketAlbum(it, it, "Air", null) },
        songs.map { MarketSong(it, it, "Air", "", null) },
    )

    private fun knows(vararg answers: Pair<MarketProvider, MarketArtistDetails?>) =
        CatalogueSide(true, answers.map { (provider, details) -> CatalogueAnswer(provider, MarketResult.Found(details)) })

    private val noCatalogue = CatalogueSide(false, emptyList())
    private val asking = CatalogueSide(true, null)
    private val phone = SourceSide(knows = false, answered = true, info = null, trouble = null)
    private fun server(info: ArtistInfo?) = SourceSide(knows = true, answered = true, info = info, trouble = null)
    private val serverAsking = SourceSide(knows = true, answered = false, info = null, trouble = null)

    private fun about(source: SourceSide, catalogue: CatalogueSide) =
        ArtistFill.section(source, catalogue, "no biography", { it.biography.ifBlank { null } }, { it.description.ifBlank { null } })

    @Test
    fun theSourceAlwaysWins() {
        val own = server(ArtistInfo("From the server.", listOf("server-1"), emptyList()))
        assertEquals(Fill.Shown("From the server.", null), about(own, knows(store to details())))
        assertEquals("server-1", ArtistFill.backdrop(own, knows(store to details())))
    }

    @Test
    fun aCatalogueFillsWhatTheSourceCannot() {
        assertEquals(Fill.Shown("From the store.", "Store"), about(phone, knows(store to details())))
        // A server that knows the artist but has no biography is filled in the same way.
        assertEquals(Fill.Shown("From the store.", "Store"), about(server(ArtistInfo("", emptyList(), emptyList())), knows(store to details())))
        assertEquals("store-1", ArtistFill.backdrop(phone, knows(store to details())))
    }

    @Test
    fun theFirstCatalogueThatHasItWins() {
        val catalogue = knows(store to details(description = ""), other to details(description = "From the other."))
        assertEquals(Fill.Shown("From the other.", "Other"), about(phone, catalogue))
    }

    @Test
    fun nothingIsShownBeforeTheSourceHasAnswered() {
        assertEquals(Fill.Loading, about(serverAsking, knows(store to details())))
        assertNull(ArtistFill.backdrop(serverAsking, knows(store to details())))
        assertEquals(Fill.Loading, about(phone, asking))
    }

    @Test
    fun nobodyKnowingSaysWhatWouldFillIt() {
        assertEquals(Fill.Missing(ArtistFill.missingLine("no biography", catalogueOn = false)), about(phone, noCatalogue))
        assertEquals(Fill.Missing(ArtistFill.missingLine("no biography", catalogueOn = true)), about(phone, knows(store to null)))
        assertNull(ArtistFill.backdrop(phone, noCatalogue))
    }

    @Test
    fun aFailedSourceOrCatalogueSaysSoWhenNothingElseFillsIt() {
        val failed = SourceSide(knows = true, answered = true, info = null, trouble = SourceTrouble.Unreachable)
        assertEquals(Fill.SourceFailed(SourceTrouble.Unreachable), about(failed, noCatalogue))
        // The catalogue fills in for a server that could not be read.
        assertEquals(Fill.Shown("From the store.", "Store"), about(failed, knows(store to details())))
        val down = CatalogueSide(true, listOf(CatalogueAnswer(store, MarketResult.Refused(MarketTrouble.NeedsUpdate))))
        assertEquals(Fill.CatalogueFailed("Store", MarketTrouble.NeedsUpdate), about(phone, down))
    }

    @Test
    fun picturesComeFromTheSourceAndTheCatalogueTogether() {
        val own = server(ArtistInfo("", listOf("server-1"), emptyList()))
        assertEquals(Fill.Shown(listOf("server-1", "store-1", "store-2"), "Store", partly = true), ArtistFill.pictures(own, knows(store to details(pictures = listOf("store-1", "store-2")))))
        // The source's show while the catalogue is still asked.
        assertEquals(Fill.Shown(listOf("server-1"), null), ArtistFill.pictures(own, asking))
        assertEquals(Fill.Shown(listOf("store-1"), "Store"), ArtistFill.pictures(phone, knows(store to details())))
        assertEquals(Fill.Missing(ArtistFill.missingLine("no pictures", catalogueOn = false)), ArtistFill.pictures(phone, noCatalogue))
    }

    @Test
    fun relatedArtistsLinkToTheOwnersOwn() {
        val daft = Artist(MediaId("phone", MediaId.Kind.Artist, "1"), "Daft Punk", 1, 1)
        val related = ArtistFill.related(details(related = listOf("daft punk", "Phoenix")), listOf(daft))
        assertEquals(listOf(RelatedArtist("daft punk", null, daft), RelatedArtist("Phoenix", null, null)), related)
    }

    @Test
    fun aRelatedArtistTheOwnerHasInTwoSourcesStillLinks() {
        val onPhone = Artist(MediaId("phone", MediaId.Kind.Artist, "1"), "Daft Punk", 1, 1)
        val onServer = Artist(MediaId("server", MediaId.Kind.Artist, "9"), "Daft Punk", 3, 30)
        val library = listOf(onPhone, onServer)
        assertEquals(onPhone, ArtistFill.related(details(related = listOf("Daft Punk")), library).single().artist)
        // The page's own source is preferred.
        assertEquals(onServer, ArtistFill.related(details(related = listOf("Daft Punk")), library, prefer = "server").single().artist)
    }

    private fun album(title: String) = Album(MediaId("phone", MediaId.Kind.Album, title), title, "Air", null, 1, null)

    private fun track(title: String) =
        Track(MediaId("phone", MediaId.Kind.Track, title), title, "AIR", null, "", null, null, null, 0, null, "")

    @Test
    fun theStoreListsWhatTheOwnerDoesNotHave() {
        val catalogue = knows(store to details(albums = listOf("Moon Safari", "Talkie Walkie"), songs = listOf("Sexy Boy", "Playground Love")))
        val albums = ArtistFill.albums(catalogue, listOf(album("moon safari")))
        assertEquals(listOf("Talkie Walkie"), (albums as Store.Shown).items.map { it.title })
        assertEquals(store, albums.provider)
        val songs = ArtistFill.songs(catalogue, listOf(track("Sexy  Boy")))
        assertEquals(listOf("Playground Love"), (songs as Store.Shown).items.map { it.title })
    }

    @Test
    fun theStoreHasNoHeadingWhenNoCatalogueKnowsTheArtist() {
        assertEquals(Store.None, ArtistFill.albums(noCatalogue, emptyList()))
        assertEquals(Store.None, ArtistFill.albums(knows(store to null), emptyList()))
        // Nor when the owner already has all it lists.
        assertEquals(Store.None, ArtistFill.albums(knows(store to details(albums = listOf("Moon Safari"))), listOf(album("Moon Safari"))))
    }

    @Test
    fun theStoreWaitsForBothListsAndSaysWhyItCannotAnswer() {
        assertEquals(Store.Loading, ArtistFill.albums(asking, emptyList()))
        assertEquals(Store.Loading, ArtistFill.albums(knows(store to details(albums = listOf("Moon Safari"))), null))
        val down = CatalogueSide(true, listOf(CatalogueAnswer(store, MarketResult.Refused(MarketTrouble.Unreachable))))
        assertEquals(Store.Failed(store, MarketTrouble.Unreachable), ArtistFill.songs(down, emptyList()))
    }
}
