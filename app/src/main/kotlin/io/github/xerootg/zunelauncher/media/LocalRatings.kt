package io.github.xerootg.zunelauncher.media

import android.annotation.SuppressLint
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Where the phone's own ratings are written: one entry per rated track. Preferences on the phone, a map in tests. */
interface RatingFile {
    fun readAll(): Map<String, String>

    /** Writes [value] under [key], or removes the key when it is null; false when it could not be written. */
    fun write(key: String, value: String?): Boolean
}

class PreferenceRatingFile(private val prefs: SharedPreferences) : RatingFile {
    override fun readAll(): Map<String, String> = prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()

    // Written at once rather than later, so a full or failing disk is known before the rating
    // shows. The shorter extension cannot say whether the write worked. A failed write has
    // still changed what the preferences hold in memory, so the old value is put back there,
    // or the next write that works would save the rating reported as not saved.
    @SuppressLint("UseKtx")
    override fun write(key: String, value: String?): Boolean {
        val before = prefs.getString(key, null)
        if (put(key, value).commit()) return true
        put(key, before).apply()
        return false
    }

    private fun put(key: String, value: String?) = prefs.edit().run { if (value == null) remove(key) else putString(key, value) }
}

/**
 * The ratings of the phone's own music, and of songs whose own source keeps none (a catalogue's),
 * kept on the phone and nowhere else, by the track's media id. Neutral tracks have no entry.
 * The file is read once, off the main thread, on the first load or rating; only this app writes
 * it, so it never needs reading again.
 */
class LocalRatings(private val file: RatingFile) {
    private val lock = Mutex()
    private var byTrack: Map<String, Rating>? = null

    private val _ratings = MutableStateFlow(Ratings.None)
    val ratings: StateFlow<Ratings> = _ratings

    suspend fun load() {
        lock.withLock { loaded() }
    }

    /** Every rating kept here of tracks from [source], by the track's key; read only, nothing sent anywhere. */
    suspend fun rated(source: String): Map<String, Rating> = lock.withLock {
        loaded().mapNotNull { (encoded, rating) ->
            MediaId.decode(encoded)?.takeIf { it.source == source && it.kind == MediaId.Kind.Track }?.let { it.key to rating }
        }.toMap()
    }

    /** Whether it was written; one that was not leaves the ratings as they were. */
    suspend fun rate(id: MediaId, rating: Rating): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        lock.withLock {
            val now = loaded().toMutableMap()
            if (!file.write(id.encoded, rating.takeIf { it != Rating.Neutral }?.name)) return@withLock false
            if (rating == Rating.Neutral) now.remove(id.encoded) else now[id.encoded] = rating
            publish(now)
            true
        }
    }

    // Called with the lock held.
    private suspend fun loaded(): Map<String, Rating> = byTrack ?: withContext(Dispatchers.IO) {
        file.readAll().mapNotNull { (key, value) -> Rating.entries.firstOrNull { it.name == value }?.let { key to it } }.toMap()
    }.also(::publish)

    private fun publish(map: Map<String, Rating>) {
        byTrack = map
        _ratings.value = Ratings { map[it.encoded] ?: Rating.Neutral }
    }
}
