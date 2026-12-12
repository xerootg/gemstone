package io.github.xerootg.gemstone.data

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ContactPhotosTest {
    private val repo = ContactsRepo(RuntimeEnvironment.getApplication())

    @Test
    fun `a contact without a picture is kept as having none, until a refresh lets it go`() = runBlocking {
        Robolectric.setupContentProvider(NoPictures::class.java, ContactsContract.AUTHORITY)
        assertNull(repo.photo(7L))
        val kept = repo.cachedPhoto(7L)
        assertNotNull(kept)
        assertNull(kept!!.bitmap)

        val before = repo.photosRead.value
        repo.refresh()
        assertNull(repo.cachedPhoto(7L))
        assertEquals(before + 1, repo.photosRead.value)
    }

    @Test
    fun `a read begun before a refresh is not kept once it finishes`() = runBlocking {
        Robolectric.setupContentProvider(Gated::class.java, ContactsContract.AUTHORITY)
        Gated.entered = CountDownLatch(1)
        Gated.release = CountDownLatch(1)
        val read = async(Dispatchers.Default) { repo.photo(7L) }
        Gated.entered.await(5, TimeUnit.SECONDS)
        repo.refresh()
        Gated.release.countDown()
        read.await()
        assertNull(repo.cachedPhoto(7L))
    }

    /** The contacts provider of a phone whose contacts have no pictures. */
    open class NoPictures : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? =
            MatrixCursor(projection ?: arrayOf(ContactsContract.Contacts.Photo.PHOTO))
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    }

    /** Holds every picture read until the test lets it go, so a refresh can land mid-read. */
    class Gated : NoPictures() {
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            return super.query(uri, projection, selection, args, sort)
        }

        companion object {
            lateinit var entered: CountDownLatch
            lateinit var release: CountDownLatch
        }
    }
}
