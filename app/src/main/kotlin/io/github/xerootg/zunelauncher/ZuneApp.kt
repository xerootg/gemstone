package io.github.xerootg.zunelauncher

import android.app.Application
import io.github.xerootg.zunelauncher.data.AppsRepo
import io.github.xerootg.zunelauncher.data.ContactsRepo
import io.github.xerootg.zunelauncher.data.Prefs

class ZuneApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var apps: AppsRepo
        private set
    lateinit var contacts: ContactsRepo
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        apps = AppsRepo(this)
        contacts = ContactsRepo(this)
        apps.refresh()
        contacts.refresh()
    }
}
