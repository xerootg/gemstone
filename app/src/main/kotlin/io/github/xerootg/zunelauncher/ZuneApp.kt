package io.github.xerootg.zunelauncher

import android.app.Application
import io.github.xerootg.zunelauncher.data.AppsRepo
import io.github.xerootg.zunelauncher.data.ContactsRepo
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.LocalMediaSource
import io.github.xerootg.zunelauncher.media.Playback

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

    /** Connects to the playback service on first use, not at startup. */
    lateinit var playback: Playback
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        apps = AppsRepo(this)
        contacts = ContactsRepo(this)
        localMedia = LocalMediaSource(this)
        artwork = Artwork(this, localMedia.revision)
        playback = Playback(this)
        apps.refresh()
        contacts.refresh()
    }
}
