package io.github.xerootg.zunelauncher

import android.app.Application
import android.os.Build
import android.util.Log
import android.util.Xml
import io.github.xerootg.zunelauncher.data.AppsRepo
import io.github.xerootg.zunelauncher.data.ContactsRepo
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.CombinedSource
import io.github.xerootg.zunelauncher.media.LocalMediaSource
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.TiltSensor
import io.github.xerootg.zunelauncher.music.RatingSaver
import io.github.xerootg.zunelauncher.sources.AccountStore
import io.github.xerootg.zunelauncher.sources.KeystoreSecretBox
import io.github.xerootg.zunelauncher.sources.PreferenceValues
import io.github.xerootg.zunelauncher.sources.Sources
import io.github.xerootg.zunelauncher.sources.feeds.FeedFetcher
import io.github.xerootg.zunelauncher.sources.feeds.FeedParser
import io.github.xerootg.zunelauncher.sources.feeds.FeedSource
import io.github.xerootg.zunelauncher.sources.feeds.FeedStore
import io.github.xerootg.zunelauncher.sources.feeds.FileBlobs
import io.github.xerootg.zunelauncher.sources.jellyfin.JellyfinClientInfo
import io.github.xerootg.zunelauncher.sources.sourceHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import java.io.File

class ZuneApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var apps: AppsRepo
        private set
    lateinit var contacts: ContactsRepo
        private set
    lateinit var localMedia: LocalMediaSource
        private set
    lateinit var artwork: Artwork
        private set

    /** The phone's music and videos and every signed-in server; see [library]. */
    lateinit var sources: Sources
        private set

    /** Every source as one: what the music and video screens and the player read. */
    val library: CombinedSource get() = sources.library

    /**
     * Every catalogue the marketplace shows, in order: for now what the signed-in servers offer.
     * A catalogue of another kind joins this list, and the marketplace screens take it as it is.
     */
    val market: StateFlow<List<MarketProvider>> get() = sources.market

    /** Listens only while the activity is in front and asks for it. */
    lateinit var tilt: TiltSensor
        private set

    /** Saves the ratings the owner sets, outliving the screen each was set on. */
    lateinit var ratingSaver: RatingSaver
        private set

    /** Connects to the playback service on first use, not at startup. */
    lateinit var playback: Playback
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        apps = AppsRepo(this)
        contacts = ContactsRepo(this)
        localMedia = LocalMediaSource(this)
        val http = sourceHttpClient()
        // Sign-ins are kept apart from the other settings, so the backup rules can leave them out.
        val accounts = AccountStore(PreferenceValues(getSharedPreferences("sources", MODE_PRIVATE)), KeystoreSecretBox())
        // Servers are told honestly which app and phone are asking.
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        // Subscriptions and places go along when moving to a new phone but never to a cloud
        // backup, as a private feed's address works as a password; the episode lists go in
        // neither, since they can always be read from the feeds again.
        // The state has a folder of its own so the rules can leave out every file kept there:
        // the half-written copies a safe write leaves behind hold the same addresses.
        val feedStore = FeedStore(FileBlobs(File(filesDir, "feeds")), FileBlobs(File(noBackupFilesDir, "feeds")), System::currentTimeMillis)
        val feeds = FeedSource(feedStore, FeedFetcher(http, FeedParser(Xml::newPullParser)), warn = { Log.w("FeedSource", it) })
        sources = Sources(localMedia, feeds, accounts, http, JellyfinClientInfo(version, Build.MODEL))
        ratingSaver = RatingSaver(library, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), retry = sources::retry)
        artwork = Artwork(this, sources.coversChanged, sources.coversReplaced, library::cover, http)
        playback = Playback(this)
        tilt = TiltSensor(this)
        apps.refresh()
        contacts.refresh()
    }
}
