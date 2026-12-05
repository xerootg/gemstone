package io.github.xerootg.zunelauncher

import android.app.Application
import android.os.Build
import io.github.xerootg.zunelauncher.data.AppsRepo
import io.github.xerootg.zunelauncher.data.ContactsRepo
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.CombinedSource
import io.github.xerootg.zunelauncher.media.LocalMediaSource
import io.github.xerootg.zunelauncher.media.Playback
import io.github.xerootg.zunelauncher.motion.TiltSensor
import io.github.xerootg.zunelauncher.music.RatingSaver
import io.github.xerootg.zunelauncher.sources.AccountStore
import io.github.xerootg.zunelauncher.sources.KeystoreSecretBox
import io.github.xerootg.zunelauncher.sources.PreferenceValues
import io.github.xerootg.zunelauncher.sources.Sources
import io.github.xerootg.zunelauncher.sources.jellyfin.JellyfinClientInfo
import io.github.xerootg.zunelauncher.sources.sourceHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
        sources = Sources(localMedia, accounts, http, JellyfinClientInfo(version, Build.MODEL))
        ratingSaver = RatingSaver(library, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), retry = sources::retry)
        artwork = Artwork(this, sources.coversChanged, library::cover, http)
        playback = Playback(this)
        tilt = TiltSensor(this)
        apps.refresh()
        contacts.refresh()
    }
}
