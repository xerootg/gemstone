package io.github.xerootg.zunelauncher.offline

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceUtil
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import io.github.xerootg.zunelauncher.media.LateAddress
import io.github.xerootg.zunelauncher.media.MediaId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The store itself, as the player and the downloads fill it: what an item is filed under, what
 * the store writes down about where it was read from, and what the evictor drops.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@OptIn(UnstableApi::class)
class OfflineStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val song = MediaId("subsonic-ab12", MediaId.Kind.Track, "tr-77")
    private val other = MediaId("subsonic-ab12", MediaId.Kind.Track, "tr-78")
    private val third = MediaId("subsonic-ab12", MediaId.Kind.Track, "tr-79")
    private val caches = ArrayList<SimpleCache>()

    @After
    fun release() = caches.forEach(SimpleCache::release)

    private fun cacheWith(evictor: CacheEvictor) =
        SimpleCache(folder.newFolder(), evictor, StandaloneDatabaseProvider(RuntimeEnvironment.getApplication())).also(caches::add)

    // Reads [id]'s late address through [cache] from an upstream answering [size] bytes, which
    // says it read them from a signed address, as a source resolving the late one does.
    private fun play(cache: SimpleCache, id: MediaId, size: Int, nameless: Boolean = true) {
        val upstream = DataSource.Factory { Signed(ByteArray(size)) }
        val source = CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(ItemKeys)
            .setUpstreamDataSourceFactory(if (nameless) NamelessDataSourceFactory(upstream) else upstream)
            .createDataSource()
        source.open(DataSpec(Uri.parse(LateAddress.media(id))))
        try {
            DataSourceUtil.readToEnd(source)
        } finally {
            source.close()
        }
    }

    private class Signed(data: ByteArray, private val inner: ByteArrayDataSource = ByteArrayDataSource(data)) : DataSource by inner {
        override fun getUri(): Uri = Uri.parse(SIGNED)
    }

    @Test
    fun aLoadIsFiledUnderItsItemsKeyAndNothingSignedIsWrittenDown() {
        val cache = cacheWith(NoOpCacheEvictor())
        play(cache, song, 64)
        val key = OfflineRules.keyOf(song)
        assertEquals(setOf(key), cache.keys)
        assertTrue(cache.isCached(key, 0, 64))
        assertNull(ContentMetadata.getRedirectedUri(cache.getContentMetadata(key)))
        for (name in cache.keys) assertFalse(name.contains("secret"))
    }

    @Test
    fun withoutTheWrapperTheSignedAddressWouldBeWrittenDown() {
        // Shows the test above tests something: the store notes where a load really came from.
        val cache = cacheWith(NoOpCacheEvictor())
        play(cache, song, 64, nameless = false)
        assertEquals(Uri.parse(SIGNED), ContentMetadata.getRedirectedUri(cache.getContentMetadata(OfflineRules.keyOf(song))))
    }

    @Test
    fun theKeyOfALoadIsItsLateAddressWhateverElseItCarries() {
        val spec = DataSpec.Builder().setUri(LateAddress.media(song)).setKey(SIGNED).build()
        assertEquals(OfflineRules.keyOf(song), ItemKeys.buildCacheKey(spec))
        assertNotEquals(SIGNED, ItemKeys.buildCacheKey(spec))
    }

    @Test
    fun theEvictorDropsTheOldestPlayedItemAndNeverAKeptOne() {
        val keptKey = OfflineRules.keyOf(song)
        val evictor = KeepingEvictor(100) { it == keptKey }.apply { holding = false }
        val cache = cacheWith(evictor)
        play(cache, other, 80)
        // A kept file makes no room for itself: what was played stays.
        play(cache, song, 80)
        assertTrue(cache.isCached(OfflineRules.keyOf(other), 0, 80))
        // A second played item does not fit with the first, so the first goes; the kept one stays.
        play(cache, third, 80)
        assertTrue(cache.getCachedSpans(OfflineRules.keyOf(other)).isEmpty())
        assertTrue(cache.isCached(OfflineRules.keyOf(third), 0, 80))
        assertTrue(cache.isCached(keptKey, 0, 80))
    }

    @Test
    fun theEvictorDropsNothingUntilWhatIsKeptIsKnown() {
        val evictor = KeepingEvictor(100) { false }
        val cache = cacheWith(evictor)
        play(cache, other, 80)
        play(cache, third, 80)
        assertTrue(cache.isCached(OfflineRules.keyOf(other), 0, 80))
        assertTrue(cache.isCached(OfflineRules.keyOf(third), 0, 80))
        // Once known, it holds to its size again.
        evictor.holding = false
        synchronized(cache) { evictor.trim(cache, 0) }
        assertTrue(cache.getCachedSpans(OfflineRules.keyOf(other)).isEmpty())
    }

    private companion object {
        const val SIGNED = "https://music.example/rest/stream?id=tr-77&u=owner&t=secret"
    }
}
